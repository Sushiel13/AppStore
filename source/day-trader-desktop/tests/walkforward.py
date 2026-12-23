"""Does "it worked on this stock before" help? Judges every past signal only on what was known that day."""
import datetime, json, pathlib, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import app, engine as E
a = app.Api(tempfile.mkdtemp()); cfg = a._cfg; nb = a._data.daily("^NSEI")[0]; s2 = E.sma(nb.c, 200)
mk = {nb.day(i): nb.c[i] > s2[i] for i in range(200, len(nb))}; dl = sorted(mk)
import bisect
def up(day): k = bisect.bisect_left(dl, day) - 1; return mk[dl[k]] if k >= 0 else None
def one(s):
    try: b, _ = a._data.daily(s)
    except Exception: return []
    if len(b) < 260: return []
    x = E.Swing(b); out = []; idx = {b.day(i).isoformat(): i for i in range(len(b))}
    for k in E.SWING:
        ts = E.backtest(x, k, E.cost_share(b.c[-1], False, cfg))
        for n, t in enumerate(ts):
            i = idx[t["day"]]; prior = [u for u in ts[:n] if idx[u["day"]] + u["bars"] < i]; liquid = sum(b.c[j] * b.v[j] for j in range(i - 20, i)) / 20 >= E.MIN_TURNOVER
            out.append((k, t["day"], t["r"], t["pct"], t["bars"], E.summary(prior)["proven"], bool(up(b.day(i))), liquid))
    # the yardstick: buy every 20th day of an uptrend, same kind of exit
    class R(E.Swing):
        def signal(self, key, i): return i >= 200 and i % 20 == 0 and self.b.c[i] > self.s200[i] and bool(self.atr[i])
    r = R(b)
    for t in E.backtest(r, "breakout", E.cost_share(b.c[-1], False, cfg)): out.append(("anyday", t["day"], t["r"], t["pct"], t["bars"], False, bool(up(datetime.date.fromisoformat(t["day"]))), True))
    return out
syms = [s for s, r in a._symbols.items() if r[4]]
with ThreadPoolExecutor(6) as p: rows = [t for l in p.map(one, syms) for t in l]
def show(name, rs):
    if not rs: print(name, "none"); return
    n = len(rs); m = sum(r[2] for r in rs) / n; sd = (sum((r[2] - m) ** 2 for r in rs) / n) ** .5
    print("%-34s n=%6d win=%.1f%% avgR=%+.3f (se %.3f) avg%%=%+.2f bars=%.0f" % (name, n, sum(r[2] > 0 for r in rs) / n * 100, m, sd / n ** .5, sum(r[3] for r in rs) / n, sum(r[4] for r in rs) / n))
for since in ("2017", "2020", "2023"):
    R = [r for r in rows if r[1] >= since and r[7]]; print("== since", since)
    show("any day in an uptrend, market up", [r for r in R if r[0] == "anyday" and r[6]])
    A = [r for r in R if r[0] != "anyday"]; show("every signal", A); show("app's BUY: proven + market up", [r for r in A if r[5] and r[6]]); show("not proven, market up", [r for r in A if not r[5] and r[6]]); show("market down", [r for r in A if not r[6]])
    for k in E.SWING: show("  " + k + " all, market up", [r for r in A if r[0] == k and r[6]]); show("  " + k + " BUY", [r for r in A if r[0] == k and r[5] and r[6]])
for y in range(2018, 2027): show("BUY in %d" % y, [r for r in rows if r[1][:4] == str(y) and r[0] != "anyday" and r[5] and r[6] and r[7]])
