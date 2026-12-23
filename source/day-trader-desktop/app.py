"""Day Trader Desk for NSE stocks: the window, the saved trades and everything the page can ask for.

Nothing here talks to a broker: the app shows signals from fixed rules, and the user places orders himself."""
import datetime
import functools
import json
import os
import re
import sys
import threading
import time
import uuid
import webbrowser
from concurrent.futures import ThreadPoolExecutor, as_completed

import engine
from market import Data, Offline

VERSION, NAME = "2.0.1", "Day Trader Desk"
HERE = getattr(sys, "_MEIPASS", os.path.dirname(os.path.abspath(__file__)))
DEFAULTS = {"lang": "", "mode": "swing", "capital": 100000, "risk_pct": 1, "max_open_risk_pct": 5, "max_position_pct": 25,
            "max_trades": 5, "max_month_loss_pct": 6, "min_reward_risk": 1, "brokerage_delivery_pct": 0,
            "brokerage_delivery_max": 20, "brokerage_intraday_pct": 0.03, "brokerage_intraday_max": 20, "dp_charge": 15.34, "practice": True}
RANGES = {"capital": (1000, 1e10), "risk_pct": (0.1, 5), "max_open_risk_pct": (0.5, 25), "max_position_pct": (1, 100),
          "max_trades": (1, 50), "max_month_loss_pct": (1, 50), "min_reward_risk": (0.5, 10),
          "brokerage_delivery_pct": (0, 3), "brokerage_delivery_max": (0, 10000), "brokerage_intraday_pct": (0, 3),
          "brokerage_intraday_max": (0, 10000), "dp_charge": (0, 200)}


class Problem(Exception):
    """Something to tell the user: a code that the page has words for in every language."""


def data_root():
    return os.environ.get("DAYTRADER_DATA") or os.path.join(os.environ.get("LOCALAPPDATA") or os.path.expanduser("~"), "DayTraderDesk")


def answers(method):
    """Turns a Problem into an answer, so that no button can fail silently."""
    @functools.wraps(method)
    def safe(self, *a):
        try:
            return dict({"ok": True}, **(method(self, *a) or {}))
        except Problem as e:
            return {"ok": False, "error": str(e)}
        except Offline as e:
            return {"ok": False, "error": e.code}
        except OSError as e:
            return {"ok": False, "error": "file", "detail": str(e)}
        except Exception as e:
            return {"ok": False, "error": "bug", "detail": "%s: %s" % (type(e).__name__, e)}
    return safe


def number(v, code="number"):
    try:
        x = float(re.sub(r"[,\s₹]", "", str(v)))
    except ValueError:
        raise Problem(code)
    if not 0 < x < 1e12:
        raise Problem(code)
    return x


class Api:
    def __init__(self, root=None, data=None):
        self._root = root or data_root()
        os.makedirs(self._root, exist_ok=True)
        self._data = data or Data(os.path.join(self._root, "cache"))
        self._lock, self._window = threading.RLock(), None
        self._cfg = dict(DEFAULTS, **{k: v for k, v in (self._load("settings.json") or {}).items() if k in DEFAULTS})
        self._trades = self._load("trades.json") or []
        with open(os.path.join(HERE, "data", "symbols.json"), encoding="utf-8") as fh:
            self._symbols = {r[0]: r for r in json.load(fh)["rows"]}
        self._scan = {"running": False}

    # ------------------------------------------------------------ files

    def _load(self, name):
        for n in (name, name + ".bak"):
            try:
                with open(os.path.join(self._root, n), encoding="utf-8") as fh:
                    return json.load(fh)
            except (OSError, ValueError):
                continue
        return None

    def _save(self, name, doc):
        path = os.path.join(self._root, name)
        with self._lock:
            with open(path + ".tmp", "w", encoding="utf-8") as fh:
                json.dump(doc, fh, indent=1, ensure_ascii=False)
            if os.path.exists(path):
                os.replace(path, path + ".bak")
            os.replace(path + ".tmp", path)

    # ------------------------------------------------------------ settings

    def state(self):
        return {"version": VERSION, "config": self._cfg, "trades": self._trades, "folder": self._root}

    def save_config(self, new):
        c = dict(self._cfg)
        for k, (lo, hi) in RANGES.items():
            if k in new:
                try:
                    v = float(re.sub(r"[,\s₹%]", "", str(new[k])))
                except ValueError:
                    raise Problem("range:%s:%g:%g" % (k, lo, hi))
                if not lo <= v <= hi:
                    raise Problem("range:%s:%g:%g" % (k, lo, hi))
                c[k] = int(v) if v == int(v) else v
        if new.get("lang") in ("en", "hi", "mr"):
            c["lang"] = new["lang"]
        if new.get("mode") in ("swing", "intraday"):
            c["mode"] = new["mode"]
        if "practice" in new:
            c["practice"] = bool(new["practice"])
        self._cfg = c
        self._save("settings.json", c)
        return {"config": c}

    # ------------------------------------------------------------ stocks

    def _info(self, sym):
        r = self._symbols.get(sym)
        if not r:
            raise Problem("unknown")
        return {"symbol": r[0], "name": r[1], "series": r[2], "sector": r[3], "index": r[4]}

    def search(self, text):
        q = " ".join(str(text or "").upper().split())
        if not q:
            return {"hits": []}
        hits = []
        for s, name, _, _, idx in self._symbols.values():
            n = name.upper()
            rank = 0 if s == q else 1 if s.startswith(q) else 2 if n.startswith(q) else 3 if " " + q in n else 4 if q in s or q in n else None
            if rank is not None:
                hits.append((rank, idx or 9999, len(s), s, name))
        return {"hits": [{"symbol": h[3], "name": h[4]} for h in sorted(hits)[:8]]}

    def market(self):
        return {"market": self._data.market()}

    def _judge(self, sym, mode, market_up, quick=False):
        info = self._info(sym)
        intraday = mode == "intraday"
        bars, meta = (self._data.five_minutes if intraday else self._data.daily)(sym)
        if len(bars) < 30:
            raise Problem("unknown")
        x = (engine.Intraday if intraday else engine.Swing)(bars)
        if quick:  # In a scan, today's price is fetched only for stocks that have a signal.
            back = 3 if intraday else 1
            if not any(x.signal(k, i) for k in (engine.INTRADAY if intraday else engine.SWING)
                       for i in range(len(bars) - back, len(bars))):
                return None
        try:
            quote = self._data.quote(sym)
        except Offline:
            quote = {"price": bars.c[-1], "prev": bars.c[-2], "change": bars.c[-1] - bars.c[-2],
                     "pct": (bars.c[-1] / bars.c[-2] - 1) * 100, "time": bars.t[-1]}
        d = engine.decide(x, quote["price"], self._cfg, market_up, None if intraday else self._data.results_in(sym),
                          intraday and info["series"] != "EQ")
        today = self._data.now().date()
        if intraday and bars.day(len(bars) - 1) != today:
            d["verdict"], d["best"] = "wait", None
            d["why"] = [w for w in d["why"] if not w["code"].startswith("sig_")] + [{"good": None, "code": "closed_intraday"}]
        d.update(mode=mode, quote=quote, as_of=bars.day(len(bars) - 1).isoformat(), **info)
        if not intraday:
            c = bars.c
            d["returns"] = {k: (quote["price"] / c[-n] - 1) * 100 if len(c) >= n else None
                            for k, n in (("1m", 21), ("6m", 126), ("1y", 250), ("5y", 1240))}
            d["rsi"], d["s50"], d["s200"] = x.r14[-1], x.s50[-1], x.s200[-1]
        d["avg_volume"] = sum(bars.v[-20:]) / 20 if not intraday else sum(bars.v[-1500:]) / 20
        if d["best"]:
            b = d["best"]
            d["plan"] = engine.size(quote["price"], b["stop"], b["target"], intraday, self._cfg, self._book(intraday=intraday), d["avg_volume"])
        return d

    def stock(self, sym, mode):
        return {"stock": self._judge(str(sym).upper(), "intraday" if mode == "intraday" else "swing", self._data.market()["up"])}

    def company(self, sym):
        self._info(sym)
        return {"company": self._data.company(sym)}

    def news(self, sym, lang):
        name = re.sub(r"\b(Limited|Ltd\.?|\(India\)|India)\b", "", self._info(sym)["name"]).strip(" .")
        try:
            return {"news": self._data.news(name, lang if lang in ("en", "hi", "mr") else "en")}
        except FileNotFoundError:
            return {"news": []}

    def chart(self, sym, rng):
        self._info(sym)
        b = self._data.chart(sym, rng)
        n = len(b)
        s50, s200 = (engine.sma(b.c, 50), engine.sma(b.c, 200)) if rng != "1d" else ([None] * n, [None] * n)
        k = {"1m": 22, "6m": 126, "1y": 250, "5y": 1240}.get(rng, n)
        step = 5 if rng == "5y" else 1
        idx = list(range(max(0, n - k), n))[::-1][::step][::-1]
        r = lambda v: None if v is None else round(v, 2)
        return {"points": [[b.t[i], r(b.c[i]), b.v[i], r(s50[i]), r(s200[i])] for i in idx]}

    # ------------------------------------------------------------ finding stocks

    def scan(self, index, mode):
        index = int(index)
        if index not in (50, 100, 200, 500):
            raise Problem("bug")
        with self._lock:
            if self._scan.get("running"):
                raise Problem("scan_running")
            job = self._scan = {"running": True, "stop": False, "done": 0, "total": 0, "found": [], "failed": 0,
                                "index": index, "mode": "intraday" if mode == "intraday" else "swing", "error": None}
        threading.Thread(target=self._scan_all, args=(job,), daemon=True).start()

    def _scan_all(self, job):
        try:
            syms = [s for s, r in self._symbols.items() if r[4] and r[4] <= job["index"]]
            job["total"], up = len(syms), self._data.market()["up"]
            with ThreadPoolExecutor(6) as pool:
                todo = {pool.submit(self._judge, s, job["mode"], up, True): s for s in syms}
                for f in as_completed(todo):
                    if job["stop"]:
                        for g in todo:
                            g.cancel()
                        break
                    job["done"] += 1
                    try:
                        d = f.result()
                    except Exception:
                        job["failed"] += 1
                        continue
                    if d and d["best"]:
                        job["found"].append(d)
            if job["failed"] == job["total"]:
                job["error"] = "net"
        except Exception as e:
            job["error"] = "bug"
            job["detail"] = repr(e)
        order = {"buy": 0, "wait": 1, "avoid": 2}
        job["found"].sort(key=lambda d: (order[d["verdict"]], -(d["best"]["avg_r"] or -9)))
        job["at"] = self._data.now().strftime("%H:%M")
        job["running"] = False

    def scan_status(self):
        j = self._scan
        return {"scan": {k: v for k, v in j.items() if k != "found" or not j["running"]}}

    def stop_scan(self):
        self._scan["stop"] = True

    # ------------------------------------------------------------ profit and risk

    def _book(self, practice=None, intraday=False):
        """What the open trades already use, and this month's losses. Practice and real money are kept apart."""
        practice = self._cfg["practice"] if practice is None else practice
        mine = [t for t in self._trades if t["practice"] == practice]
        live = [t for t in mine if not t.get("closed")]
        month = self._data.now().strftime("%Y-%m")
        done = sum(t["net"] for t in mine if t.get("closed", "").startswith(month))
        return {"risk": sum(max((t["entry"] - t["stop"]) * t["qty"], 0) for t in live),
                "invested": sum(t["entry"] * t["qty"] for t in live), "count": len(live), "month_loss": max(-done, 0)}

    def plan(self, sym, mode, entry, stop, target, practice, qty):
        """Shares, profit and loss for prices the user can change."""
        intraday = mode == "intraday"
        e, s, t = number(entry), number(stop), number(target)
        try:
            b, _ = self._data.daily(sym)
            vol = sum(b.v[-20:]) / 20
        except Offline:
            vol = None
        p = engine.size(e, s, t, intraday, self._cfg, self._book(bool(practice)), vol)
        p["suggested"] = p["qty"]
        if qty not in (None, "") and "levels" not in p["blocks"]:
            q = int(number(qty, "qty"))
            p.update(engine.outcome(e, s, t, q, intraday, self._cfg), qty=q)
            if q <= p["suggested"]:
                p["blocks"] = [x for x in p["blocks"] if x != "too_small"]
        return {"plan": p}

    def add_trade(self, sym, mode, entry, stop, target, qty, practice, rule):
        info, e, s, t = self._info(sym), number(entry), number(stop), number(target)
        q = int(number(qty, "qty"))
        if not (s < e < t) or q < 1:
            raise Problem("levels")
        key = rule if rule in engine.SWING or rule in engine.INTRADAY else None
        self._trades.append({"id": uuid.uuid4().hex[:10], "symbol": info["symbol"], "name": info["name"],
                             "mode": "intraday" if mode == "intraday" else "swing", "rule": key, "entry": e, "stop": s,
                             "first_stop": s, "target": t, "qty": q, "practice": bool(practice), "rang": [],
                             "opened": self._data.now().strftime("%Y-%m-%d %H:%M")})
        self._save("trades.json", self._trades)
        return {"trades": self._trades}

    def _trade(self, tid):
        for t in self._trades:
            if t["id"] == tid:
                return t
        raise Problem("bug")

    def close_trade(self, tid, price):
        t, p = self._trade(tid), number(price)
        cost = engine.charges(t["entry"], p, t["qty"], t["mode"] == "intraday", self._cfg)
        t.update(exit=p, charges=round(cost, 2), net=round((p - t["entry"]) * t["qty"] - cost, 2),
                 closed=self._data.now().strftime("%Y-%m-%d %H:%M"))
        self._save("trades.json", self._trades)
        return {"trades": self._trades}

    def raise_stop(self, tid, price):
        """A stop only ever moves up: moving it down is how small losses become big ones."""
        t, p = self._trade(tid), number(price)
        if p <= t["stop"]:
            raise Problem("stop_down")
        t["stop"], t["rang"] = p, [r for r in t["rang"] if r != "stop"]
        self._save("trades.json", self._trades)
        return {"trades": self._trades}

    def delete_trade(self, tid):
        self._trades = [t for t in self._trades if t["id"] != tid]
        self._save("trades.json", self._trades)
        return {"trades": self._trades}

    def follow(self):
        """Prices, profit so far and news for every open trade. Each event is told once."""
        now, live, events, failed = self._data.now(), [], [], 0
        for t in [x for x in self._trades if not x.get("closed")]:
            try:
                q = self._data.quote(t["symbol"])
            except Offline:
                failed += 1
                continue
            p = q["price"]
            net = (p - t["entry"]) * t["qty"] - engine.charges(t["entry"], p, t["qty"], t["mode"] == "intraday", self._cfg)
            r = (p - t["entry"]) / (t["entry"] - t["first_stop"])
            opened = datetime.datetime.strptime(t["opened"][:10], "%Y-%m-%d").date()
            days = sum((opened + datetime.timedelta(n)).weekday() < 5 for n in range(1, (now.date() - opened).days + 1))
            hit = []
            if p <= t["stop"]:
                hit.append("stop")
            elif p >= t["target"]:
                hit.append("target")
            elif r >= 1 and t["stop"] < t["entry"]:
                hit.append("lock")  # one risk in profit: time to move the stop up to the entry
            if t["mode"] == "intraday" and (now.time() >= engine.SQUARE_OFF or days >= 1):
                hit.append("time")
            elif t["mode"] == "swing" and t["rule"] and days >= engine.SWING[t["rule"]][2]:
                hit.append("time")
            fresh = [h for h in hit if h not in t["rang"]]
            if fresh:
                t["rang"] += fresh
                events += [{"kind": h, "symbol": t["symbol"], "price": p, "id": t["id"]} for h in fresh]
            live.append({"id": t["id"], "price": p, "net": net, "r": r, "days": days, "hit": hit})
        if events:
            self._save("trades.json", self._trades)
            self._attention()
        return {"live": live, "events": events, "failed": failed}

    def _attention(self):
        if self._window:
            try:
                self._window.restore()
                self._window.show()
            except Exception:
                pass
        if sys.platform == "win32":
            import winsound
            winsound.MessageBeep(winsound.MB_ICONEXCLAMATION)

    # ------------------------------------------------------------ outside

    def link(self, url):
        if re.match(r"^https?://[^\s\"'<>]+$", str(url)):
            webbrowser.open(url)

    def open_folder(self):
        if sys.platform == "win32":
            os.startfile(self._root)


for _name, _f in list(vars(Api).items()):  # every method the page can see
    if not _name.startswith("_"):
        setattr(Api, _name, answers(_f))


def selftest(window, api, path):
    """CI: uses the installed app on live data in the real window, in all three languages."""
    out = {"ok": False}
    try:
        window.events.loaded.wait(60)
        for step in ("ready", "stock", "scan", "hi", "mr"):
            window.evaluate_js("window.selftest && selftest(%s)" % json.dumps(step))
            end, r = time.time() + 150, ""
            while time.time() < end and not r:
                time.sleep(0.4)
                r = window.evaluate_js("window.selftestDone === %s ? document.body.innerText : ''" % json.dumps(step))
            out[step] = r[:4000]
            if not r:
                raise RuntimeError("step %s never finished" % step)
            time.sleep(4)  # Time for CI to take a picture.
        out["ok"] = True
    except Exception as e:
        out["error"] = repr(e)
        out["page"] = window.evaluate_js("document.body.innerText.slice(0,1500)")
    with open(path, "w", encoding="utf-8") as fh:
        json.dump(out, fh, indent=1, ensure_ascii=False)
    window.destroy()


def main():
    import webview
    api = Api()
    window = webview.create_window("%s %s" % (NAME, VERSION), os.path.join(HERE, "ui", "index.html"), js_api=api, width=1280, height=880,
                                   min_size=(940, 640), background_color="#f3f5f7")
    api._window = window
    args = (window, api, sys.argv[2]) if len(sys.argv) > 2 and sys.argv[1] == "--selftest" else None
    try:
        # Private: a fresh port and no kept cache. Otherwise every version shares one address, and after an
        # update the window can go on showing the old version's saved page.
        webview.start(selftest if args else None, args, gui="edgechromium" if sys.platform == "win32" else None,
                      private_mode=True)
    except Exception as e:
        if sys.platform != "win32" or args:
            raise
        import ctypes
        ctypes.windll.user32.MessageBoxW(0, "Day Trader Desk needs Microsoft Edge WebView2, which is part of Windows 11 "
                                         "and most Windows 10 PCs.\n\nInstall it from Microsoft, then open the app again.\n\n%s"
                                         % e, NAME, 0x10)
        webbrowser.open("https://developer.microsoft.com/microsoft-edge/webview2/")


if __name__ == "__main__":
    main()
