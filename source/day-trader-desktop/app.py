"""Day Trader Desk: a Windows window around the day-trader-skill tools.

Each button runs one of the original tools (vendor/) in its own process and shows its JSON.
Nothing here talks to a broker: the app ends at a ticket that you place yourself.
"""
import functools
import json
import os
import re
import runpy
import subprocess
import sys
import tempfile
import threading
import webbrowser

VERSION = "1.0.0"
NAME = "Day Trader Desk"
HERE = getattr(sys, "_MEIPASS", os.path.dirname(os.path.abspath(__file__)))
VENDOR = os.path.join(HERE, "vendor")
DEMO = os.path.join(HERE, "demo")
DEMO_NOW = "2026-10-19 10:15"
TOOLS = {"scan", "news", "entry", "exit", "timemachine", "size", "check", "ticket", "alerts", "facts", "ptr"}
SYMBOL = re.compile(r"^[A-Z]{1,5}([.-][A-Z])?$")

# Big, heavily traded US stocks, so that a scan takes seconds instead of minutes.
POPULAR = ("AAPL MSFT NVDA AMZN GOOGL META TSLA AVGO AMD NFLX JPM V MA BAC WFC GS MS C UNH JNJ LLY PFE MRK ABBV "
           "XOM CVX COP KO PEP PG WMT COST HD LOW MCD SBUX NKE DIS CMCSA T VZ TMUS INTC QCOM MU TXN ORCL CRM ADBE "
           "NOW IBM CSCO PLTR SNOW CRWD PANW NET DDOG SHOP UBER ABNB LYFT DASH PYPL COIN HOOD SOFI AFRM ROKU RBLX "
           "BA CAT DE GE GM F RIVN LCID AAL DAL UAL CCL RCL MARA RIOT SMCI ARM TSM BABA PDD NIO DKNG MRNA GME AMC").split()

NUMBERS = {  # setting: (lowest, highest)
    "budget": (1, 1e9), "cash_buffer_pct": (0, 100), "max_position_pct": (1, 100), "max_order_usd": (1, 1e9),
    "max_loss_per_trade_usd": (0.01, 1e9), "max_daily_loss_usd": (0.01, 1e9), "max_trades_per_day": (0, 1000),
    "min_reward_risk": (0, 100)}
TIMES = ("no_entries_before", "no_entries_after", "flat_by")


class Problem(Exception):
    """Something to tell the user in plain words."""


def run_tool(argv):
    """The other side of Api._run: `app --tool NAME OUT ERR args...` runs one vendor script."""
    name, out, err, args = argv[0], argv[1], argv[2], argv[3:]
    if name not in TOOLS:
        return 2
    # Files instead of pipes: a Windows app without a console has no standard output.
    sys.stdout = open(out, "w", encoding="utf-8", buffering=1)
    sys.stderr = open(err, "w", encoding="utf-8", buffering=1)
    sys.argv = [name + ".py"] + args
    code = 0
    try:
        runpy.run_path(os.path.join(VENDOR, name + ".py"), run_name="__main__")
    except SystemExit as e:
        code = e.code if isinstance(e.code, int) else (0 if e.code is None else 1)
        if isinstance(e.code, str):
            print(e.code, file=sys.stderr)
    except Exception as e:  # shown to the user as the tool's error
        print("%s.py: %s: %s" % (name, type(e).__name__, e), file=sys.stderr)
        code = 1
    sys.stdout.flush()
    sys.stderr.flush()
    return code


def symbols(text, most=60):
    out = []
    for s in re.split(r"[\s,;]+", str(text or "").upper().strip()):
        if not s:
            continue
        if not SYMBOL.match(s):
            raise Problem('"%s" is not a US stock symbol. Use symbols like TSLA or BRK.B.' % s[:12])
        s = s.replace("-", ".")
        if s not in out:
            out.append(s)
    if len(out) > most:
        raise Problem("That is %d symbols. Use up to %d at a time." % (len(out), most))
    return out


def price(value, what):
    try:
        p = float(str(value).replace(",", "").replace("$", "").strip())
    except ValueError:
        raise Problem("Type %s as a number, like 364.18." % what)
    if not 0 < p < 1e7:
        raise Problem("%s must be above zero." % what[0].upper() + what[1:])
    return p


def data_root():
    base = os.environ.get("DAYTRADER_DATA") or os.path.join(
        os.environ.get("LOCALAPPDATA") or os.path.expanduser("~"), "DayTraderDesk")
    return base


def answers(method):
    """Turns a Problem into an answer, so that no button can fail silently."""
    @functools.wraps(method)
    def safe(self, *a):
        try:
            return dict({"ok": True}, **(method(self, *a) or {}))
        except Problem as e:
            return {"ok": False, "error": str(e)}
        except OSError as e:
            return {"ok": False, "error": "Windows could not read or save a file: %s" % e}
    return safe


class Api:
    """Everything the page can call. Every method returns {"ok": true, ...} or {"ok": false, "error": "..."}."""

    def __init__(self, root=None):
        self._root = root or data_root()
        self._demo = False
        self._jobs = {}
        self._lock = threading.Lock()
        self._window = None

    # ------------------------------------------------------------ files and tools

    def _home(self):
        """The real desk and the demo never share files."""
        d = os.path.join(self._root, "demo" if self._demo else "desk")
        os.makedirs(os.path.join(d, "trader", "state"), exist_ok=True)
        cfg = os.path.join(d, "trader", "config.json")
        if not os.path.exists(cfg):
            with open(os.path.join(VENDOR, "config.example.json"), encoding="utf-8") as fh:
                c = json.load(fh)
            c["sec_user_agent"] = ""
            self._save(cfg, c)
        return d

    @staticmethod
    def _save(path, doc):
        tmp = path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as fh:
            json.dump(doc, fh, indent=2)
        os.replace(tmp, path)

    def _file(self, name):
        try:
            with open(os.path.join(self._home(), "trader", name), encoding="utf-8") as fh:
                return json.load(fh)
        except (OSError, ValueError):
            return None

    def _forget(self, *names):
        for n in names:
            try:
                os.remove(os.path.join(self._home(), "trader", n))
            except OSError:
                pass

    def _run(self, tool, *args, **kw):
        """Runs one tool. Returns (exit code, output, error text)."""
        job = kw.get("job", tool)
        args = [str(a) for a in args]
        if self._demo and tool != "ptr":
            if kw.get("clock", True) and "--now" not in args:
                args += ["--now", DEMO_NOW]
        elif not self._demo and "--now" in args:
            raise Problem("The clock can only be set in the demo.")
        me = [sys.executable] if getattr(sys, "frozen", False) else [sys.executable, os.path.abspath(__file__)]
        with tempfile.TemporaryDirectory(prefix="daytrader-") as tmp:
            out, err = os.path.join(tmp, "out"), os.path.join(tmp, "err")
            env = dict(os.environ, PYTHONUTF8="1")
            p = subprocess.Popen(me + ["--tool", tool, out, err] + args, cwd=self._home(), env=env,
                                 stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
                                 creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
            with self._lock:
                self._jobs[job] = (p, err)
            try:
                p.wait(timeout=kw.get("timeout", 180))
            except subprocess.TimeoutExpired:
                p.kill()
                p.wait()
                raise Problem("This took too long and was stopped. Check the internet connection and try again.")
            finally:
                with self._lock:
                    stopped = job not in self._jobs
                    self._jobs.pop(job, None)
            if stopped:
                raise Problem("Stopped.")
            return p.returncode, self._text(out), self._text(err)

    @staticmethod
    def _text(path):
        try:
            with open(path, encoding="utf-8", errors="replace") as fh:
                return fh.read()
        except OSError:
            return ""

    @staticmethod
    def _plain(err):
        """The last error line, without the script's name in front."""
        lines = [ln.strip() for ln in err.splitlines() if ln.strip() and not ln.startswith("usage:")]
        text = re.sub(r"^\w+\.py: (error: )?", "", lines[-1]) if lines else ""
        if re.search(r"getaddrinfo|Name or service|urlopen|timed out|unreachable|refused|Tunnel", text):
            return "Could not reach the data source. Check the internet connection and try again."
        if "429" in text:
            return "The free data source is busy (too many requests). Wait a minute and try again."
        return text[:1].upper() + text[1:] if text else "The tool stopped without saying why. Try again."

    def _json(self, tool, *args, **kw):
        """Runs a tool with --json. An exit code of 1 often only means "not yet", so the output decides."""
        _, out, err = self._run(tool, *(args + ("--json",)), **kw)
        try:
            return json.loads(out)
        except ValueError:
            raise Problem(self._plain(err or out))

    def _offline(self, name):
        return ["--offline", os.path.join(DEMO, name)] if self._demo else []

    # ------------------------------------------------------------ what the page calls

    def state(self):
        plan = self._file("plan.json")
        return {"version": VERSION, "demo": self._demo, "config": self._file("config.json"),
                "watchlist": self._file("watchlist.json"), "entry": self._file("check.json"), "plan": plan,
                "timemachine": self._file("timemachine.json"), "alerts": (self._file("alerts.json") or {}).get("rules", []),
                "folder": os.path.join(self._home(), "trader")}

    def demo(self, on):
        self._demo = bool(on)
        if self._demo:  # Always starts fresh.
            d = os.path.join(self._home(), "trader")
            for root, _, files in os.walk(d):
                for f in files:
                    os.remove(os.path.join(root, f))
        return self.state()

    def clock(self):
        return {"clock": self._json("alerts", "clock", job="clock")}

    def stop(self, job):
        with self._lock:
            p = self._jobs.pop(job, None)
        if p:
            p[0].kill()

    def progress(self, job):
        with self._lock:
            p = self._jobs.get(job)
        lines = self._text(p[1]).strip().splitlines() if p else []
        return {"text": lines[-1][:160] if lines else ""}

    def scan(self, mode, which, text):
        if mode not in ("orb", "daily"):
            raise Problem("Unknown scan.")
        args = [mode]
        if self._demo:
            args += self._offline("wall5m-2026-10-19.json.gz" if mode == "orb" else "daily-spark-2026-10-19.json")
            args += ["--min-price", 0, "--min-volume", 0]
            if mode == "daily":
                args += ["--now", "2026-10-20 08:00"]
        elif which == "all":
            if not os.path.exists(os.path.join(self._home(), "trader", "universe.txt")):
                self._json("scan", "universe", job="scan")
        else:
            syms = POPULAR if which == "popular" else symbols(text, 200)
            if not syms:
                raise Problem("Type at least one symbol to scan.")
            args += ["--symbols", ",".join(syms)]
        return {"scan": self._json("scan", *args, timeout=1800)}

    def entry(self, symbol, setup, level, interval):
        s = symbols(symbol, 1)
        if not s:
            raise Problem("Type a stock symbol, like TSLA.")
        if self._demo and s[0] != "TSLA":
            raise Problem("The demo has saved prices for TSLA only. Leave the demo to check %s." % s[0])
        args = ["check", s[0], "--interval", "1m" if interval == "1m" and not self._demo else "5m"]
        if setup == "level":
            args += ["--setup", "level", "--level", price(level, "the price to close above")]
        r = self._json("entry", *(args + ["--write"] + self._offline("entry-TSLA.json")))
        old = self._file("plan.json")
        if r.get("status") != "triggered" or not old or old.get("symbol") != r.get("symbol") \
                or old.get("date") != r.get("date") or old.get("entry") != (r.get("trigger") or {}).get("price"):
            self._forget("plan.json", "timemachine.json", "orders.json", "state/risk.json")
        # check.json is the page's copy. The tool writes its own entry.json, and only on a trigger.
        if r.get("status") != "triggered":
            self._forget("entry.json")
        self._save(os.path.join(self._home(), "trader", "check.json"), r)
        return {"entry": r}

    def plan(self, stop, stop_value, target, target_value, entry_price):
        """Sets stop and target, from the trigger or, with entry_price, ahead of it."""
        args = ["plan"]
        e = self._file("check.json")
        if not e:
            raise Problem("Check an entry first, in step 1.")
        rng = e.get("opening_range") or {}
        if entry_price in (None, "") and e.get("status") != "triggered":
            raise Problem("There is no entry yet. Wait for it, or type a price to plan ahead.")
        if entry_price not in (None, ""):
            args += ["--symbol", e["symbol"], "--date", e["date"], "--entry", price(entry_price, "the entry price")]
            if e.get("setup") == "orb" and rng.get("complete"):
                args += ["--setup", "orb", "--or-high", rng["high"], "--or-low", rng["low"],
                         "--or-minutes", rng.get("minutes", 15)]
            else:
                args += ["--setup", "level"]
        stops = {"or-mid": "or-mid", "or-low": "or-low"}
        if stop in ("price", "pct", "atr"):
            stops[stop] = "%s:%s" % (stop, price(stop_value, "the stop"))
        if stop not in stops:
            raise Problem("Choose a stop.")
        args += ["--stop", stops[stop]]
        if target == "price":
            args += ["--target", "price:%s" % price(target_value, "the target")]
        elif re.match(r"^\d(\.\d)?R$", str(target)):
            args += ["--target", target]
        else:
            raise Problem("Choose a target.")
        if stop == "atr":
            args += self._offline("entry-TSLA.json")
        r = self._json("exit", *(args + ["--write"]))
        self._forget("timemachine.json", "orders.json", "state/risk.json")
        return {"plan": r}

    def _need_plan(self):
        p = self._file("plan.json")
        if not p:
            raise Problem("Set a stop and target first, in step 2.")
        return p

    def odds(self):
        if not self._need_plan().get("entry_time"):
            raise Problem("The replay starts at the time you got in, so it needs a real entry. You can still size the trade.")
        return {"odds": self._json("timemachine", "run", "--write", *self._offline("TSLA-60d5m.json.gz"))}

    def size(self):
        """Budget, then the risk check, then the ticket: one press, three tools."""
        self._need_plan()
        self._forget("orders.json", "state/risk.json")
        s = self._json("size", "--write")
        out = {"size": s, "risk": None, "ticket": None}
        if not (s.get("sizing") or {}).get("refusal") and s.get("orders"):
            out["risk"] = self._json("check")
            out["ticket"] = self._json("ticket", "show")
        return out

    def placed(self, reply, filled):
        """Records an order the user placed at their own broker, so that the daily limits count it."""
        code, out, err = self._run("ticket", "approve", "--index", 1, "--reply", str(reply or ""))
        if code:
            raise Problem(self._plain(err or out))
        args = ["result", "--index", 1, "--status", "placed", "--note", "placed by hand at the broker"]
        if filled not in (None, ""):
            args += ["--filled-price", price(filled, "the filled price"),
                     "--filled-qty", (self._file("orders.json") or {}).get("orders", [{}])[0].get("qty", "")]
        code, out, err = self._run("ticket", *args)
        if code:
            raise Problem(self._plain(err or out))
        self._run("alerts", "add", "--from-plan", clock=False)
        return {"alerts": (self._file("alerts.json") or {}).get("rules", [])}

    def new_trade(self):
        self._forget("check.json", "entry.json", "plan.json", "timemachine.json", "orders.json", "state/risk.json")

    def news(self, tickers, hours):
        t = ["TSLA", "AAPL", "KO"] if self._demo else symbols(tickers, 20)
        if not t:
            raise Problem("Type at least one symbol.")
        args = ["--tickers"] + t + ["--all", "--dry-run", "--hours", int(price(hours or 48, "the hours"))]
        if self._demo:
            args += ["--user-agent", "Demo demo@example.com", "--now", "2026-10-19T14:15:00Z"]
        elif not (self._file("config.json") or {}).get("sec_user_agent"):
            args += ["--no-sec"]
        return {"news": self._json("news", *(args + self._offline("news")))}

    def alerts(self):
        return {"alerts": (self._file("alerts.json") or {}).get("rules", []),
                "rang": self._file("state/alerts.json") or {}}

    def add_alert(self, kind, symbol, value, label):
        args = ["add"]
        if kind == "bell":
            args += ["--opening-bell"]
        elif kind == "time":
            if not re.match(r"^([01]\d|2[0-3]):[0-5]\d$", str(value)):
                raise Problem("Type the New York time like 15:55.")
            args += ["--at", value, "--label", (label or "time alert")[:60]]
        else:
            s = symbols(symbol, 1)
            if not s:
                raise Problem("Type a stock symbol, like TSLA.")
            if kind not in ("above", "below", "pct"):
                raise Problem("Choose what to watch.")
            args += ["--symbol", s[0], "--" + kind, price(value, "the percent" if kind == "pct" else "the price")]
        code, out, err = self._run("alerts", *args, clock=False)
        if code:
            raise Problem(self._plain(err or out))
        return self.alerts()

    def remove_alert(self, rule_id):
        doc = self._file("alerts.json") or {"rules": []}
        doc["rules"] = [r for r in doc.get("rules", []) if r.get("id") != rule_id]
        self._save(os.path.join(self._home(), "trader", "alerts.json"), doc)
        return self.alerts()

    def reset_alert(self, rule_id):
        self._run("alerts", "reset", str(rule_id), clock=False)
        return self.alerts()

    def check_alerts(self):
        if not (self._file("alerts.json") or {}).get("rules"):
            return {"check": {"rings": [], "errors": [], "quotes": {}}}
        args = ["check"] + (["--now", "2026-10-19 15:55"] if self._demo else []) + self._offline("alerts")
        r = self._json("alerts", *args, job="check_alerts")
        for x in r.get("rings", []):  # The tools speak to Claude's command line; this app has none.
            x["message"] = re.sub(r"close it: trader-broker .*$", "close it at your broker.", x.get("message", ""))
        if r.get("rings"):
            self._attention()
        return {"check": r}

    def _attention(self):
        """Brings the window back and flashes it in the taskbar."""
        if self._window:
            try:
                self._window.restore()
                self._window.show()
            except Exception:
                pass
        if sys.platform == "win32":
            import winsound
            winsound.MessageBeep(winsound.MB_ICONEXCLAMATION)

    def facts(self, tickers):
        t = ["AAPL"] if self._demo else symbols(tickers, 5)
        if not t:
            raise Problem("Type a symbol, like AAPL.")
        args = t + ["--quarters", 6]
        if self._demo:
            args += ["--user-agent", "Demo demo@example.com"]
        elif not (self._file("config.json") or {}).get("sec_user_agent"):
            raise Problem("The SEC asks every reader for a name and email. Add yours in Settings, then try again.")
        return {"facts": self._json("facts", *(args + self._offline("analyst")), clock=False)}

    def congress(self, member, since):
        args = ["index", "--limit", 60]
        if member:
            args += ["--member", str(member).strip()[:40]]
        if since:
            if not re.match(r"^\d{4}-\d\d-\d\d$", since):
                raise Problem("Type the date like 2026-10-01.")
            args += ["--since", since, "--year", since[:4]]
        if self._demo:
            args = [a for a in args] + ([] if since else ["--year", 2026])
        rows = self._json("ptr", *(args + self._offline("2026FD.zip")))
        rows.sort(key=lambda r: r.get("filed") or "", reverse=True)
        return {"filings": rows}

    def save_config(self, new):
        c = self._file("config.json") or {}
        for k, (lo, hi) in NUMBERS.items():
            if k in new:
                try:
                    v = float(new[k])
                except (TypeError, ValueError):
                    raise Problem("%s must be a number." % k.replace("_", " ").replace("usd", "(USD)").capitalize())
                if not lo <= v <= hi:
                    raise Problem("%s must be between %g and %g." % (
                        k.replace("_", " ").replace("usd", "(USD)").capitalize(), lo, hi))
                c[k] = int(v) if v == int(v) else v
        for k in TIMES:
            if k in new:
                if not re.match(r"^([01]\d|2[0-3]):[0-5]\d$", str(new[k])):
                    raise Problem("Type times like 09:45.")
                c[k] = new[k]
        if "blocked" in new:
            c["blocked"] = symbols(new["blocked"], 200)
        if "pdt_guard" in new:
            c["pdt_guard"] = bool(new["pdt_guard"])
        if "sec_user_agent" in new:
            ua = " ".join(str(new["sec_user_agent"]).split())[:120]
            if ua and not re.match(r"^.+ [^@\s]+@[^@\s]+\.[^@\s]+$", ua):
                raise Problem("For the SEC, type a name and an email, like: Asha Rao asha@example.com")
            c["sec_user_agent"] = ua
        self._save(os.path.join(self._home(), "trader", "config.json"), c)
        self._forget("orders.json", "state/risk.json")
        return {"config": c}

    def link(self, url):
        if re.match(r"^https://[^\s\"'<>]+$", str(url)):
            webbrowser.open(url)

    def open_folder(self):
        if sys.platform == "win32":
            os.startfile(os.path.join(self._home(), "trader"))


for _name, _f in list(vars(Api).items()):  # every method the page can see
    if not _name.startswith("_"):
        setattr(Api, _name, answers(_f))


def selftest(window, api, path):
    """CI: walks the demo in the real window and writes down what it shows."""
    result = {"ok": False}
    try:
        window.events.loaded.wait(60)
        for step in ("ready", "demo", "entry", "plan", "odds", "size"):
            window.evaluate_js("window.selftest && selftest(%s)" % json.dumps(step))
            import time
            end = time.time() + 60
            while time.time() < end:
                r = window.evaluate_js("window.selftestDone === %s ? document.body.innerText : ''" % json.dumps(step))
                if r:
                    break
                time.sleep(0.3)
            else:
                raise RuntimeError("step %s never finished" % step)
            result[step] = r[:3000]
        result["ok"] = "PASS" in r and "BUY 8 TSLA" in r
        time.sleep(8)  # Time for CI to take a picture.
    except Exception as e:
        result["error"] = repr(e)
        result["page"] = window.evaluate_js("JSON.stringify([!!window.pywebview, Object.keys((window.pywebview||{}).api||{}), window.isReady, document.body.innerText.slice(0,500)])")
    with open(path, "w", encoding="utf-8") as fh:
        json.dump(result, fh, indent=1)
    window.destroy()


def main():
    if len(sys.argv) > 4 and sys.argv[1] == "--tool":
        sys.exit(run_tool(sys.argv[2:]))
    import webview
    api = Api()
    window = webview.create_window(NAME, os.path.join(HERE, "ui", "index.html"), js_api=api, width=1240, height=860,
                                   min_size=(900, 640), background_color="#f3f5f7")
    api._window = window
    args = (window, api, sys.argv[2]) if len(sys.argv) > 2 and sys.argv[1] == "--selftest" else None
    try:
        webview.start(selftest if args else None, args, gui="edgechromium" if sys.platform == "win32" else None,
                      private_mode=False, storage_path=os.path.join(data_root(), "webview"))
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
