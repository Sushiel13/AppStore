"""The rules: indicators, strategies, their past results, the verdict, charges and position size.

Pure Python with no network, so that every number on the screen can be tested. Buying only.
All strategy settings are fixed round numbers. They were not tuned to past prices.
"""
import datetime

IST = datetime.timezone(datetime.timedelta(hours=5, minutes=30))

# key: (ATRs from entry to stop, target as a multiple of the risk, longest holding in bars)
SWING = {"breakout": (2.0, 2.0, 40), "pullback": (1.5, 2.0, 20), "supertrend": (2.0, 2.0, 40), "dip": (2.0, 1.0, 10)}
INTRADAY = {"orb": (None, 2.0, 75), "vwap": (None, 2.0, 75)}
MIN_TRADES, MIN_EDGE = 10, 0.05   # past trades, and average R after charges, before a signal counts as proven
# Judged only on what was known each day (tests/walkforward.py), its buy signals lost money across the Nifty 500.
NO_BUY = {"supertrend"}
MIN_TURNOVER = 5e7                # rupees a day: under 5 crore, a stock can be hard to sell
SQUARE_OFF = datetime.time(15, 15)


class Bars:
    """Prices, oldest first. t = seconds since 1970."""

    def __init__(self, t, o, h, l, c, v):
        self.t, self.o, self.h, self.l, self.c, self.v = t, o, h, l, c, v

    def __len__(self):
        return len(self.c)

    def upto(self, n):
        return Bars(*(x[:n] for x in (self.t, self.o, self.h, self.l, self.c, self.v)))

    def day(self, i):
        return datetime.datetime.fromtimestamp(self.t[i], IST).date()

    def time(self, i):
        return datetime.datetime.fromtimestamp(self.t[i], IST).time()


# ---------------------------------------------------------------- indicators (None until there are enough bars)

def sma(x, n):
    out, s = [None] * len(x), 0.0
    for i, v in enumerate(x):
        s += v
        if i >= n:
            s -= x[i - n]
        if i >= n - 1:
            out[i] = s / n
    return out


def ema(x, n):
    out, k, e = [None] * len(x), 2 / (n + 1), None
    for i, v in enumerate(x):
        if i == n - 1:
            e = sum(x[:n]) / n
        elif i >= n:
            e += (v - e) * k
        out[i] = e
    return out


def rsi(c, n):
    """Wilder's RSI."""
    out, g, d = [None] * len(c), 0.0, 0.0
    for i in range(1, len(c)):
        up, dn = max(c[i] - c[i - 1], 0), max(c[i - 1] - c[i], 0)
        if i <= n:
            g += up / n
            d += dn / n
        else:
            g, d = (g * (n - 1) + up) / n, (d * (n - 1) + dn) / n
        if i >= n:
            out[i] = 100.0 if d == 0 else 100 - 100 / (1 + g / d)
    return out


def atr(b, n=14):
    out, a = [None] * len(b), 0.0
    for i in range(1, len(b)):
        tr = max(b.h[i], b.c[i - 1]) - min(b.l[i], b.c[i - 1])
        a = a + tr / n if i <= n else (a * (n - 1) + tr) / n
        if i >= n:
            out[i] = a
    return out


def highest_before(h, n):
    """The highest high of the n bars before each bar."""
    return [max(h[i - n:i]) if i >= n else None for i in range(len(h))]


def supertrend(b, a, k=3.0):
    """True while the trend is up."""
    up, hi, lo = [None] * len(b), None, None
    for i in range(len(b)):
        if a[i] is None:
            continue
        mid = (b.h[i] + b.l[i]) / 2
        top, bot = mid + k * a[i], mid - k * a[i]
        if hi is not None:
            top = top if top < hi or b.c[i - 1] > hi else hi
            bot = bot if bot > lo or b.c[i - 1] < lo else lo
        was = up[i - 1] if i and up[i - 1] is not None else True
        up[i] = b.c[i] >= bot if was else b.c[i] > top
        hi, lo = top, bot
    return up


class Swing:
    """Daily bars with everything the swing rules look at."""

    def __init__(self, b):
        self.b = b
        self.s50, self.s200, self.e20 = sma(b.c, 50), sma(b.c, 200), ema(b.c, 20)
        self.vol, self.atr = sma(b.v, 20), atr(b)
        self.r14, self.r2 = rsi(b.c, 14), rsi(b.c, 2)
        self.top = highest_before(b.h, 55)
        self.st = supertrend(b, self.atr)

    def signal(self, key, i):
        b, c = self.b, self.b.c
        if i < 200 or not self.atr[i] or c[i] <= self.s200[i]:
            return False  # every rule buys only in a long-term uptrend
        if key == "breakout":
            return c[i] > self.top[i] and b.v[i] > 1.5 * (self.vol[i - 1] or 1e18)
        if key == "pullback":
            return (self.s50[i] > self.s200[i] and min(b.l[i - 2:i + 1]) <= self.e20[i] < c[i] and c[i] > b.h[i - 1])
        if key == "supertrend":
            return bool(self.st[i]) and self.st[i - 1] is False
        return self.r2[i] < 10  # dip

    def stop(self, key, i, entry):
        return entry - SWING[key][0] * self.atr[i]


class Intraday:
    """5-minute bars. Every trade ends the same day."""

    def __init__(self, b):
        self.b = b
        n = len(b)
        self.pos, self.vwap, self.rng, self.vavg = [0] * n, [0.0] * n, [None] * n, [0.0] * n
        day, pv, vv = None, 0.0, 0.0
        for i in range(n):
            if b.day(i) != day:
                day, pv, vv, start = b.day(i), 0.0, 0.0, i
            self.pos[i] = i - start
            pv += (b.h[i] + b.l[i] + b.c[i]) / 3 * b.v[i]
            vv += b.v[i]
            self.vwap[i] = pv / vv if vv else b.c[i]
            self.vavg[i] = vv / (i - start + 1)
            if i - start >= 2:  # the first 15 minutes
                self.rng[i] = (max(b.h[start:start + 3]), min(b.l[start:start + 3]))

    def signal(self, key, i):
        b, p = self.b, self.pos[i]
        if p < 3 or b.time(i) > datetime.time(14, 30) or self.rng[i] is None:
            return False
        if key == "orb":
            top = self.rng[i][0]
            return b.c[i] > top and max(b.c[i - p + 3:i], default=0) <= top
        return p >= 9 and b.c[i - 1] <= self.vwap[i - 1] and b.c[i] > self.vwap[i] and b.v[i] > self.vavg[i]

    def stop(self, key, i, entry):
        if key == "orb":
            return sum(self.rng[i]) / 2
        return min(self.b.l[i - 5:i + 1])


def backtest(x, key, cost):
    """Every past trade of one rule. Buys at the next bar's open. `cost` is the round trip as a share of the price.

    The stop is checked before the target, and a gap through the stop sells at the worse opening price."""
    b, intraday = x.b, isinstance(x, Intraday)
    _, mult, longest = (INTRADAY if intraday else SWING)[key]
    trades, i = [], 0
    while i < len(b) - 1:
        if not x.signal(key, i) or (intraday and b.day(i + 1) != b.day(i)):
            i += 1
            continue
        e = b.o[i + 1]
        s = x.stop(key, i, e)
        if e - s < e * 0.002:  # too tight to be real
            i += 1
            continue
        tgt, j, out, why = e + mult * (e - s), i + 1, None, None
        while out is None:
            last = intraday and (b.time(j) >= SQUARE_OFF or j + 1 == len(b) or b.day(j + 1) != b.day(j))
            if j > i + 1 and b.o[j] <= s:
                out, why = b.o[j], "stop"
            elif b.l[j] <= s:
                out, why = s, "stop"
            elif b.h[j] >= tgt:
                out, why = max(tgt, b.o[j]) if j > i + 1 else tgt, "target"
            elif last or j - i >= longest:
                out, why = b.c[j], "time"
            elif j == len(b) - 1:
                break  # still open today: not a result yet
            else:
                j += 1
        if out is None:
            break
        trades.append({"day": b.day(i + 1).isoformat(), "entry": e, "exit": out, "why": why, "bars": j - i,
                       "r": (out - e - e * cost) / (e - s), "pct": (out / e - 1 - cost) * 100})
        i = j if not intraday else j + 1
    return trades


def summary(trades):
    n = len(trades)
    if not n:
        return {"n": 0, "win": None, "avg_r": None, "avg_pct": None, "bars": None, "worst_run": 0, "proven": False}
    # Proven = it paid after charges over all its trades, and again over the newer half on its own.
    run = worst = 0
    for t in trades:
        run = run + 1 if t["r"] <= 0 else 0
        worst = max(worst, run)
    avg = sum(t["r"] for t in trades) / n
    return {"n": n, "win": sum(t["r"] > 0 for t in trades) / n, "avg_r": avg, "worst_run": worst,
            "avg_pct": sum(t["pct"] for t in trades) / n, "bars": sum(t["bars"] for t in trades) / n,
            "proven": n >= MIN_TRADES and avg >= MIN_EDGE and sum(t["r"] for t in trades[n // 2:]) > 0}


# ---------------------------------------------------------------- charges (NSE cash market, rates of 2026)

def charges(buy, sell, qty, intraday, cfg):
    """All costs of a round trip in rupees, before income tax."""
    b, s = buy * qty, sell * qty
    pct, cap = (cfg["brokerage_intraday_pct"], cfg["brokerage_intraday_max"]) if intraday else (
        cfg["brokerage_delivery_pct"], cfg["brokerage_delivery_max"])
    broker = sum(min(x * pct / 100, cap) for x in (b, s))
    stt = s * 0.00025 if intraday else (b + s) * 0.001
    exchange, sebi = (b + s) * 0.0000307, (b + s) * 0.000001
    stamp = b * (0.00003 if intraday else 0.00015)
    dp = 0 if intraday else cfg["dp_charge"]
    return broker + stt + exchange + sebi + stamp + (broker + exchange + sebi) * 0.18 + dp


def cost_share(price, intraday, cfg):
    """A round trip's charges as a share of the price, for a typical order of 1 lakh rupees."""
    q = 100000 / price
    return charges(price, price, q, intraday, cfg) / 100000


# ---------------------------------------------------------------- position size and limits

def size(entry, stop, target, intraday, cfg, book, avg_volume=None):
    """How many shares, and what they can win or lose. `book` = {"risk", "invested", "count", "month_loss"} in rupees."""
    out = {"qty": 0, "limits": [], "blocks": [], "entry": entry, "stop": stop, "target": target}
    if not (0 < stop < entry < target):
        out["blocks"].append("levels")
        return out
    cap = cfg["capital"]
    per = entry - stop + charges(entry, stop, 1, intraday, dict(cfg, dp_charge=0))
    want = max(cap * cfg["risk_pct"] / 100 - (0 if intraday else cfg["dp_charge"]), 0)
    room = cap * cfg["max_open_risk_pct"] / 100 - book["risk"]
    limits = {"risk": want / per, "position": cap * cfg["max_position_pct"] / 100 / entry,
              "cash": max(cap - book["invested"], 0) / entry, "open_risk": max(room, 0) / per}
    if avg_volume:
        limits["volume"] = avg_volume * 0.01
    by = min(limits, key=limits.get)
    q = int(limits[by] + 1e-9)
    if book["count"] >= cfg["max_trades"]:
        out["blocks"].append("max_trades")
    if book["month_loss"] >= cap * cfg["max_month_loss_pct"] / 100:
        out["blocks"].append("month_loss")
    rr = (target - entry) / (entry - stop)
    if rr < cfg["min_reward_risk"] - 1e-9:
        out["blocks"].append("reward_risk")
    if q < 1:
        out["blocks"].append("too_small")
    out.update(qty=q, limited_by=by, reward_risk=rr)
    return dict(out, **outcome(entry, stop, target, q, intraday, cfg))


def outcome(entry, stop, target, q, intraday, cfg):
    """Rupees at the target and at the stop, after charges."""
    ct, cs = charges(entry, target, q, intraday, cfg) if q else 0, charges(entry, stop, q, intraday, cfg) if q else 0
    even = entry
    for _ in range(4):  # charges depend a little on the selling price
        even = entry + (charges(entry, even, q, intraday, cfg) / q if q else 0)
    return {"cost": entry * q, "profit": (target - entry) * q - ct, "loss": (entry - stop) * q + cs,
            "charges_target": ct, "charges_stop": cs, "breakeven": even}


# ---------------------------------------------------------------- the verdict

def decide(x, price, cfg, market_up, results_in=None, intraday_banned=False):
    """Runs every rule on one stock and turns the outcome into buy / wait / avoid, with the reasons.

    Reasons are codes with numbers; the page puts them in the user's language."""
    b, intraday = x.b, isinstance(x, Intraday)
    rules, why = [], []
    say = lambda good, code, **kw: why.append(dict(kw, good=good, code=code))
    n = len(b)
    out = {"verdict": "wait", "why": why, "rules": rules, "best": None, "price": price}
    if n < (260 if not intraday else 75 * 15):
        say(None, "short_history")
        return out
    i = n - 1
    cost = cost_share(price, intraday, cfg)
    for key in (INTRADAY if intraday else SWING):
        # Intraday signals stay on for 3 bars, as free prices arrive a little late. Daily ones for the last bar only.
        fresh = [k for k in range(i, i - (3 if intraday else 1), -1) if x.signal(key, k) and (not intraday or b.day(k) == b.day(i))]
        trades = backtest(x, key, cost)
        r = dict(summary(trades), key=key, on=bool(fresh), last=trades[-5:][::-1])
        if fresh:
            k = fresh[0]
            s, mult = x.stop(key, k, price), (INTRADAY if intraday else SWING)[key][1]
            r.update(at=b.c[k], when=b.t[k], stop=s, target=price + mult * (price - s))
            step = x.atr[k] if not intraday else (b.c[k] - x.stop(key, k, b.c[k]))
            if price > b.c[k] + 0.75 * step:
                r["late"] = True
            elif price < b.c[k] - 0.75 * step:
                r["failed"] = True
        rules.append(r)
    if intraday:
        days = max(len({b.day(k) for k in range(max(0, n - 75 * 20), n)}), 1)
        turnover = sum(b.c[k] * b.v[k] for k in range(max(0, n - 75 * 20), n)) / days
        above = price > x.vwap[i]
        say(above, "vwap_above" if above else "vwap_below", v=x.vwap[i])
    else:
        turnover = sum(b.c[k] * b.v[k] for k in range(n - 20, n)) / 20
        above = price > x.s200[i]
        say(above, "trend_up" if above else "trend_down", v=x.s200[i], pct=abs(price / x.s200[i] - 1) * 100)
        if above and x.s50[i] < x.s200[i]:
            say(False, "mid_trend_down")
        if x.r14[i] > 75:
            say(False, "overheated", v=x.r14[i])
        out["watch"] = x.top[i] if x.top[i] and x.top[i] > price else max(b.h[-55:])
    say(market_up, {True: "market_up", False: "market_down", None: "market_unknown"}[market_up])
    liquid = turnover >= MIN_TURNOVER
    if not liquid:
        say(False, "illiquid", v=turnover)
    soon = results_in is not None and 0 <= results_in <= 5 and not intraday
    if soon:
        say(False, "results_soon", n=results_in)
    if intraday_banned:
        say(False, "no_intraday")
    on = [r for r in rules if r["on"]]
    usable = [r for r in on if not r.get("late") and not r.get("failed") and r["key"] not in NO_BUY]
    proven = sorted((r for r in usable if r["proven"]), key=lambda r: -r["avg_r"])
    for r in on:
        code = "sig_late" if r.get("late") else "sig_failed" if r.get("failed") else "sig_off" if r["key"] in NO_BUY else "sig_proven" if r["proven"] else (
            "sig_few" if r["n"] < MIN_TRADES else "sig_weak")
        say(code == "sig_proven", code, rule=r["key"], n=r["n"], win=(r["win"] or 0) * 100, r=r["avg_r"] or 0)
    if not on:
        say(None, "no_signal")
    if intraday_banned or not liquid or (not above and not intraday):
        out["verdict"] = "avoid"
    elif proven and market_up is not False and not soon:
        out["verdict"] = "buy"
    if usable:
        best = (proven or sorted(usable, key=lambda r: -(r["avg_r"] or -9)))[0]
        out["best"] = {k: best[k] for k in ("key", "stop", "target", "n", "win", "avg_r", "bars", "proven")}
    return out
