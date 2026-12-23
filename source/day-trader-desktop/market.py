"""Prices, company facts and news for NSE stocks, from free public sources, kept on disk for a while.

Yahoo Finance's endpoints are unofficial: they can lag, change or refuse. Google News feeds are for personal use."""
import calendar
import datetime
import email.utils
import gzip
import hashlib
import http.cookiejar
import json
import os
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET

from engine import IST, Bars

UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"
HOSTS = ("https://query2.finance.yahoo.com", "https://query1.finance.yahoo.com")
NIFTY = "^NSEI"


class Offline(Exception):
    """No answer from the internet. code: net / busy / unknown"""

    def __init__(self, code):
        super().__init__(code)
        self.code = code


class Data:
    def __init__(self, folder, fixtures=None, now=None):
        self.folder, self.fixtures, self._now = folder, fixtures, now
        os.makedirs(folder, exist_ok=True)
        self.web = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.crumb, self.lock, self.pause_until = None, threading.Lock(), 0

    def now(self):
        return self._now or datetime.datetime.now(IST)

    # ------------------------------------------------------------ getting and keeping

    def _http(self, url, timeout=20):
        wait = self.pause_until - time.time()
        if wait > 0:
            time.sleep(min(wait, 20))
        req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "*/*", "Accept-Language": "en-IN,en"})
        try:
            with self.web.open(req, timeout=timeout) as r:
                return r.read()
        except urllib.error.HTTPError as e:
            e.close()
            if e.code == 429:
                self.pause_until = time.time() + 6
                raise Offline("busy")
            raise Offline("unknown" if e.code in (400, 404, 422) else "net")
        except (OSError, ValueError):
            raise Offline("net")

    def _yahoo(self, path):
        last = None
        for turn in range(3):
            try:
                return json.loads(self._http(HOSTS[turn % 2] + path))
            except Offline as e:
                last = e
                if e.code == "unknown":
                    raise
            except ValueError:
                last = Offline("net")
        raise last

    def _keep(self, name, seconds, fetch):
        """The kept copy when it is young enough; otherwise a new one; the old one if the internet fails."""
        if self.fixtures:
            try:
                with gzip.open(os.path.join(self.fixtures, name + ".json.gz"), "rt", encoding="utf-8") as fh:
                    return json.load(fh)
            except OSError:
                raise Offline("unknown")
        safe = urllib.parse.quote(name, safe="") + ".json.gz"
        path = os.path.join(self.folder, safe)
        try:
            age = time.time() - os.path.getmtime(path)
        except OSError:
            age = None
        if age is None or age > seconds:
            try:
                doc = fetch()
                tmp = "%s.%d.tmp" % (path, threading.get_ident())
                with gzip.open(tmp, "wt", encoding="utf-8", compresslevel=3) as fh:
                    json.dump(doc, fh, separators=(",", ":"))
                os.replace(tmp, path)
                return doc
            except Offline as e:
                if age is None or age > 5 * 86400 or e.code == "unknown":
                    raise
        try:
            with gzip.open(path, "rt", encoding="utf-8") as fh:
                return json.load(fh)
        except (OSError, ValueError, EOFError):
            try:
                os.remove(path)
            except OSError:
                pass
            raise Offline("net")

    # ------------------------------------------------------------ prices

    @staticmethod
    def ticker(sym):
        return sym if sym.startswith("^") else sym + ".NS"

    def _chart(self, sym, rng, step, seconds):
        t = self.ticker(sym)

        def fetch():
            d = self._yahoo("/v8/finance/chart/%s?range=%s&interval=%s" % (urllib.parse.quote(t), rng, step))
            if not (d.get("chart") or {}).get("result"):
                raise Offline("unknown")
            return d
        res = self._keep("%s-%s" % (t, rng), seconds, fetch)["chart"]["result"][0]
        q = (res.get("indicators", {}).get("quote") or [{}])[0]
        rows = [r for r in zip(res.get("timestamp") or [], q.get("open") or [], q.get("high") or [], q.get("low") or [],
                               q.get("close") or [], q.get("volume") or []) if None not in r[:5] and min(r[1:5]) > 0]
        rows = [r[:5] + (r[5] or 0,) for r in rows]
        return Bars(*(list(c) for c in zip(*rows))) if rows else Bars([], [], [], [], [], []), res.get("meta") or {}

    def daily(self, sym):
        """10 years of finished days. Today joins 15 minutes after the close."""
        now = self.now()
        # A copy made after today's close stays good until the next close.
        close = now.replace(hour=15, minute=45, second=0, microsecond=0)
        if now < close:
            close -= datetime.timedelta(days=1)
        b, meta = self._chart(sym, "10y", "1d", (now - close).total_seconds())
        n = len(b)
        while n and (b.day(n - 1) > now.date() or (b.day(n - 1) == now.date() and now.time() < datetime.time(15, 45))):
            n -= 1
        return b.upto(n), meta

    def five_minutes(self, sym):
        b, meta = self._chart(sym, "60d", "5m", 60)
        n, now = len(b), self.now().timestamp()
        while n and (b.t[n - 1] % 300 or b.t[n - 1] + 300 > now or b.time(n - 1) >= datetime.time(15, 30)):
            n -= 1  # the bar being made now, and the closing print
        keep = [i for i in range(n) if b.t[i] % 300 == 0 and b.time(i) < datetime.time(15, 30)]
        return Bars(*([x[i] for i in keep] for x in (b.t, b.o, b.h, b.l, b.c, b.v))), meta

    def quote(self, sym, seconds=45):
        _, m = self._chart(sym, "1d", "5m", seconds)
        p, prev = m.get("regularMarketPrice"), m.get("chartPreviousClose") or m.get("previousClose")
        if not p:
            raise Offline("unknown")
        return {"price": p, "prev": prev, "change": p - prev if prev else 0, "pct": (p / prev - 1) * 100 if prev else 0,
                "time": m.get("regularMarketTime"), "high": m.get("regularMarketDayHigh"), "low": m.get("regularMarketDayLow"),
                "volume": m.get("regularMarketVolume"), "high52": m.get("fiftyTwoWeekHigh"), "low52": m.get("fiftyTwoWeekLow"),
                "name": m.get("longName") or m.get("shortName")}

    def chart(self, sym, rng):
        if rng == "1d":
            b, _ = self._chart(sym, "1d", "5m", 60)
            keep = [i for i in range(len(b)) if b.t[i] % 300 == 0]
            return Bars(*([x[i] for i in keep] for x in (b.t, b.o, b.h, b.l, b.c, b.v)))
        return self.daily(sym)[0]

    def market(self):
        """Is NSE open, and which way is the Nifty 50 going?"""
        now, q = self.now(), None
        try:
            q = self.quote(NIFTY)
        except Offline:
            pass
        hours = now.weekday() < 5 and datetime.time(9, 15) <= now.time() < datetime.time(15, 30)
        # Holidays show themselves: on one, the last Nifty price is from an earlier day.
        fresh = bool(q and q["time"] and datetime.datetime.fromtimestamp(q["time"], IST).date() == now.date())
        up = None
        try:
            c = self.daily(NIFTY)[0].c
            up = c[-1] > sum(c[-200:]) / 200 if len(c) >= 200 else None
        except Offline:
            pass
        return {"open": hours and fresh, "holiday": hours and bool(q) and not fresh and now.time() > datetime.time(9, 35),
                "now": now.strftime("%Y-%m-%d %H:%M"), "nifty": q, "up": up}

    # ------------------------------------------------------------ the company

    def _summary(self, sym):
        t = self.ticker(sym)
        mods = "assetProfile,summaryDetail,defaultKeyStatistics,financialData,calendarEvents,majorHoldersBreakdown,earnings"

        def fetch():
            for turn in range(2):
                with self.lock:
                    if not self.crumb:
                        try:
                            self._http("https://fc.yahoo.com")
                        except Offline:
                            pass  # answers 404, but sets the cookie
                        self.crumb = self._http(HOSTS[1] + "/v1/test/getcrumb").decode("utf-8", "replace")
                try:
                    d = self._yahoo("/v10/finance/quoteSummary/%s?modules=%s&crumb=%s" % (
                        urllib.parse.quote(t), mods, urllib.parse.quote(self.crumb)))
                    if d["quoteSummary"]["result"]:
                        return d
                except (Offline, KeyError, TypeError):
                    if turn:
                        raise Offline("net")
                self.crumb = None
            raise Offline("unknown")
        return self._keep(t + "-summary", 12 * 3600, fetch)["quoteSummary"]["result"][0]

    def _series(self, sym):
        t = self.ticker(sym)
        types = "quarterlyNetIncome,quarterlyTotalRevenue,quarterlyOperatingRevenue,annualNetIncome,annualTotalRevenue,annualOperatingRevenue,annualStockholdersEquity,annualTotalDebt"
        d = self._keep(t + "-series", 24 * 3600, lambda: self._yahoo(
            "/ws/fundamentals-timeseries/v1/finance/timeseries/%s?symbol=%s&type=%s&period1=1500000000&period2=%d" % (
                urllib.parse.quote(t), urllib.parse.quote(t), types, time.time() + 86400)))
        out = {}
        for r in d["timeseries"]["result"] or []:
            k = r["meta"]["type"][0]
            out[k] = {x["asOfDate"]: x["reportedValue"]["raw"] for x in (r.get(k) or []) if x}
        return out

    def results_in(self, sym):
        """Days to the next results, or None."""
        try:
            days = [d["raw"] for d in self._summary(sym)["calendarEvents"]["earnings"]["earningsDate"]]
        except (Offline, KeyError, TypeError):
            return None
        ahead = [(datetime.datetime.fromtimestamp(d, IST).date() - self.now().date()).days for d in days]
        ahead = [d for d in ahead if d >= 0]
        return min(ahead) if ahead else None

    def company(self, sym):
        s = self._summary(sym)
        raw = lambda mod, key: ((s.get(mod) or {}).get(key) or {}).get("raw") if isinstance((s.get(mod) or {}).get(key), dict) else (s.get(mod) or {}).get(key)
        K, D, F, H = "defaultKeyStatistics", "summaryDetail", "financialData", "majorHoldersBreakdown"
        out = {"market_cap": raw(D, "marketCap"), "pe": raw(D, "trailingPE"), "forward_pe": raw(D, "forwardPE"),
               "pb": raw(K, "priceToBook"), "book": raw(K, "bookValue"), "eps": raw(K, "trailingEps"),
               "dividend_yield": raw(D, "dividendYield"), "roe": raw(F, "returnOnEquity"), "margin": raw(F, "profitMargins"),
               "debt_equity": raw(F, "debtToEquity"), "sales_growth": raw(F, "revenueGrowth"),
               "profit_growth": raw(F, "earningsGrowth"), "avg_volume": raw(D, "averageVolume"), "beta": raw(D, "beta"),
               "promoters": raw(H, "insidersPercentHeld"), "institutions": raw(H, "institutionsPercentHeld"),
               "analysts": raw(F, "numberOfAnalystOpinions"), "analyst_low": raw(F, "targetLowPrice"),
               "analyst_mean": raw(F, "targetMeanPrice"), "analyst_high": raw(F, "targetHighPrice"),
               "about": (s.get("assetProfile") or {}).get("longBusinessSummary"), "website": (s.get("assetProfile") or {}).get("website"),
               "industry": (s.get("assetProfile") or {}).get("industry"), "results_in": self.results_in(sym)}
        # Infosys and a few others report in US dollars: per-share figures then don't match a rupee price.
        out["currency"] = raw(F, "financialCurrency") or "INR"
        if out["currency"] != "INR":
            cmp_ = raw(F, "currentPrice")
            out["pb"], out["eps"] = None, cmp_ / out["pe"] if cmp_ and out["pe"] else None
        cal = ((s.get("calendarEvents") or {}).get("earnings") or {})
        dates = [d["raw"] for d in cal.get("earningsDate") or [] if d.get("raw")]
        out["results_date"] = datetime.datetime.fromtimestamp(min(dates), IST).date().isoformat() if dates else None
        out["results_estimated"] = bool(cal.get("isEarningsDateEstimate"))
        out["quarters"], out["years"] = [], []
        try:
            x = self._series(sym)
            for name, per in (("quarters", "quarterly"), ("years", "annual")):
                sales = x.get(per + "TotalRevenue") or x.get(per + "OperatingRevenue") or {}
                profit = x.get(per + "NetIncome") or {}
                out[name] = [{"end": e, "sales": sales.get(e), "profit": profit.get(e)}
                             for e in sorted(set(sales) | set(profit))[-5:]]
        except (Offline, KeyError, TypeError):
            pass
        # Fills sales the first source leaves out: "3Q2026" is a calendar quarter there.
        fin = (s.get("earnings") or {}).get("financialsChart") or {}
        for q in fin.get("quarterly") or []:
            try:
                n, y = int(q["date"][0]), int(q["date"][2:])
                end = "%d-%02d-%02d" % (y, n * 3, calendar.monthrange(y, n * 3)[1])
            except (KeyError, ValueError):
                continue
            row = next((r for r in out["quarters"] if r["end"] == end), None)
            if row is None:
                row = {"end": end, "sales": None, "profit": None}
                out["quarters"] = sorted(out["quarters"] + [row], key=lambda r: r["end"])[-5:]
            row["sales"] = row["sales"] or (q.get("revenue") or {}).get("raw")
            row["profit"] = row["profit"] if row["profit"] is not None else (q.get("earnings") or {}).get("raw")
        for y in fin.get("yearly") or []:
            for row in out["years"]:
                if row["end"][:4] == str(y.get("date")) and row["sales"] is None:
                    row["sales"] = (y.get("revenue") or {}).get("raw")
        return out

    def news(self, name, lang):
        def fetch():
            q = urllib.parse.quote('"%s" share when:14d' % name if lang == "en" else "%s share when:14d" % name)
            url = "https://news.google.com/rss/search?q=%s&hl=%s&gl=IN&ceid=IN:%s" % (q, "en-IN" if lang == "en" else lang, lang)
            return self._http(url).decode("utf-8", "replace")
        if self.fixtures:
            with open(os.path.join(self.fixtures, "news_%s.xml" % lang), encoding="utf-8") as fh:
                xml = fh.read()
        else:
            xml = self._keep("news-%s-%s" % (lang, hashlib.sha1(name.encode()).hexdigest()[:16]), 1800, fetch)
        try:
            items = ET.fromstring(xml).findall("./channel/item")
        except ET.ParseError:
            raise Offline("net")
        out = []
        for i in items:
            title, src = i.findtext("title") or "", i.findtext("source") or ""
            try:
                when = email.utils.parsedate_to_datetime(i.findtext("pubDate")).timestamp()
            except (TypeError, ValueError):
                continue
            if src and title.endswith(" - " + src):
                title = title[:-len(src) - 3]
            out.append({"title": title, "source": src, "link": i.findtext("link") or "", "time": when})
        return sorted(out, key=lambda x: -x["time"])[:25]
