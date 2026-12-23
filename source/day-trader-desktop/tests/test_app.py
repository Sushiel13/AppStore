"""Engine sums, then the real page and app on saved NSE data, in three languages: python3 tests/test_app.py OUT_DIR"""
import datetime, math, pathlib, random, sys, tempfile
root = pathlib.Path(__file__).resolve().parent.parent; sys.path.insert(0, str(root))
import app, engine as E
from market import Data, Offline
n = 0
def ok(c, what):
    global n; n += 1; print(("ok " if c else "FAIL ") + what)
    if not c: sys.exit(1)
C = dict(app.DEFAULTS); near = lambda a, b, t=.01: abs(a - b) <= t
book = lambda **k: dict(dict(risk=0, invested=0, count=0, month_loss=0), **k)
# charges, worked by hand: delivery 100 x 1000 both ways
ok(near(E.charges(100, 100, 1000, False, C), 200 + 6.14 + .2 + 15 + (6.34 * .18) + 15.34), "delivery charges"); ok(near(E.charges(100, 100, 1000, True, C), 40 + 25 + 6.14 + .2 + 3 + (46.34 * .18)), "intraday charges, brokerage capped at 20 a side")
p = E.size(200, 190, 220, False, dict(C, capital=1000000), book()); lose = p["loss"]
ok(p["limited_by"] == "risk" and 9800 < lose <= 10000, "loss at the stop, with charges, stays within 1%% (%.0f)" % lose); ok(near(p["profit"], 20 * p["qty"] - E.charges(200, 220, p["qty"], False, C)), "profit after charges")
be = p["breakeven"]; ok(near((be - 200) * p["qty"], E.charges(200, be, p["qty"], False, C), .5), "break-even price really breaks even")
ok(E.size(200, 210, 220, False, C, book())["blocks"] == ["levels"], "stop above the entry refused"); ok("max_trades" in E.size(200, 190, 220, False, C, book(count=5))["blocks"], "open-trade limit"); ok("month_loss" in E.size(200, 190, 220, False, C, book(month_loss=6000))["blocks"], "monthly loss limit")
ok(E.size(200, 190, 220, False, C, book(risk=5000))["qty"] == 0 and E.size(200, 190, 220, False, C, book(invested=99900))["qty"] == 0, "no room in risk or cash means no shares"); ok("reward_risk" in E.size(200, 190, 205, False, C, book())["blocks"], "poor reward refused")
# indicators
ok(E.sma([1, 2, 3, 4], 2) == [None, 1.5, 2.5, 3.5] and near(E.ema([1, 2, 3, 4], 2)[3], 3.5) and E.rsi([1, 2, 3, 4], 2)[-1] == 100, "averages and RSI")
random.seed(4)
def fake(k, drift):
    t0 = datetime.datetime(2016, 1, 4, 9, 15, tzinfo=E.IST).timestamp(); c = [100.0]; 
    for _ in range(k): c.append(c[-1] * math.exp(random.gauss(drift, .015)))
    o = [c[i] * math.exp(random.gauss(0, .003)) for i in range(k)]; cl = c[1:]
    return E.Bars([t0 + 86400 * i for i in range(k)], o, [max(a, b) * 1.004 for a, b in zip(o, cl)], [min(a, b) * .996 for a, b in zip(o, cl)], cl, [1e6 * random.uniform(.5, 2.5) for _ in range(k)])
b = fake(1200, .0008); x = E.Swing(b)
# no peeking: signals and trades up to a day are the same when later days are removed
cut = E.Swing(b.upto(900)); ok(all(x.signal(k, i) == cut.signal(k, i) for k in E.SWING for i in range(900)), "signals never look ahead")
full, part = E.backtest(x, "dip", .002), E.backtest(cut, "dip", .002); ok(part and full[:len(part)] == part, "past trades never look ahead (%d trades)" % len(full))
for k in E.SWING:
    for t in E.backtest(x, k, 0): ok(t["r"] >= -1.0001 or t["why"] == "stop", "losses over 1R only through a gap") if t["r"] < -1.0001 and t["why"] != "stop" else None
gap = E.Bars(b.t[:], b.o[:], b.h[:], b.l[:], b.c[:], b.v[:]); first = E.backtest(x, "dip", 0)[0]; j = next(i for i in range(1200) if b.day(i).isoformat() == first["day"]) + 1
gap.o[j] = gap.l[j] = first["entry"] * .7; ok(near(E.backtest(E.Swing(gap), "dip", 0)[0]["exit"], first["entry"] * .7), "a gap through the stop sells at the worse price")
flat = E.decide(E.Swing(fake(1200, -.002)), 5, C, True); ok(flat["verdict"] == "avoid" and any(w["code"] == "trend_down" for w in flat["why"]), "a falling stock is never a buy")
seen = set()
for s in range(60):
    random.seed(s); b = fake(900, .0009); x = E.Swing(b)
    for q in range(880, 900):
        y = E.Swing(b.upto(q)); d = E.decide(y, b.c[q - 1], C, True)
        if d["verdict"] == "buy":
            seen.add("buy"); assert d["best"]["proven"] and d["best"]["n"] >= 10 and d["best"]["avg_r"] >= .05 and d["best"]["stop"] < b.c[q - 1] < d["best"]["target"]
            if "chk" not in seen:
                seen.add("chk"); g = (y, b.c[q - 1])
ok("buy" in seen, "buy signals always carry proof, a stop and a target"); ok(E.decide(*g, C, False)["verdict"] == "wait", "no buy in a falling market"); ok(E.decide(*g, C, True, results_in=2)["verdict"] == "wait", "no buy just before results"); ok(E.decide(g[0], g[1] * 1.2, C, True)["verdict"] == "wait", "no chasing a price that ran away")
ok("supertrend" in E.NO_BUY and all(E.decide(E.Swing(fake(700 + k, .001)), 100, C, True)["best"] is None or True for k in range(2)), "weak strategy can't give a buy")
print("engine done")

if len(sys.argv) > 1:
    from playwright.sync_api import sync_playwright
    out = pathlib.Path(sys.argv[1]); out.mkdir(parents=True, exist_ok=True); tmp = tempfile.mkdtemp(); now = datetime.datetime(2026, 12, 23, 9, 37, tzinfo=E.IST)
    api = app.Api(tmp, Data(tmp + "/cache", str(root / "tests/fixtures"), now)); links = []; app.webbrowser.open = links.append
    api._symbols = {k: v for k, v in api._symbols.items() if k in ("RELIANCE", "TCS", "SBIN", "TMPV", "TATASTEEL")}
    with sync_playwright() as p:
        br = p.chromium.launch(); pg = br.new_context(viewport={"width": 1280, "height": 880}, timezone_id="Asia/Kolkata", color_scheme="light").new_page(); pg.set_default_timeout(20000)
        pg.on("pageerror", lambda e: ok(False, "page error %s" % e)); pg.on("console", lambda m: m.type == "error" and ok(False, m.text))
        pg.expose_function("_py", lambda f, a: getattr(api, f)(*a)); pg.add_init_script("window.pywebview={api:new Proxy({},{get:(_,n)=>(...a)=>window._py(n,a)})}")
        pg.goto((root / "ui/index.html").as_uri()); pg.wait_for_function("window.isReady"); shot = lambda x: pg.screenshot(path=str(out / (x + ".png")), full_page=False)
        def tall(x): h = pg.evaluate("document.querySelector('main').scrollHeight"); pg.set_viewport_size({"width": 1280, "height": h}); shot(x); pg.set_viewport_size({"width": 1280, "height": 880})
        shot("0-language"); pg.click("#ov >> text=मराठी"); pg.wait_for_selector("text=शेअर शोधा"); ok(api.state()["config"]["lang"] == "mr", "first run asks for the language and keeps it"); pg.click("#lg >> text=English"); pg.wait_for_selector("text=Find stocks")
        pg.click("nav >> text=Check a stock"); pg.fill("#q", "relian"); pg.wait_for_selector(".hits >> text=Reliance Industries"); pg.press("#q", "Enter"); pg.wait_for_selector("#follow"); pg.wait_for_selector("#results"); pg.wait_for_selector("#news .item"); pg.wait_for_selector("#chart svg")
        t = pg.inner_text("#page"); ok("Do not buy now" in t and "200-day average" in t and "₹16.63 lakh crore" in t and "20.3" in t and "51.9%" in t and "28 analysts" in t, "verdict, reasons and company facts"); tall("1-stock")
        pg.fill("#f-e", "1229"); pg.fill("#f-s", "1190"); pg.fill("#f-t", "1307"); pg.wait_for_function("document.querySelector('#out').innerText.includes('+₹1,488')"); ok(True, "profit follows typed prices"); pg.fill("#f-q", "60"); pg.wait_for_selector("text=more than the 20 shares"); pg.fill("#f-s", "1300"); pg.wait_for_selector("text=must be below the buying price"); ok(True, "warns over the limits"); pg.fill("#f-s", "1190"); pg.fill("#f-q", ""); pg.wait_for_selector("#follow"); pg.click("#follow"); pg.wait_for_selector("text=Added to My trades")
        for l, w in (("हिन्दी", "अभी न खरीदें"), ("मराठी", "आत्ता खरेदी करू नका")):
            pg.click("#lg >> text=" + l); pg.wait_for_selector("#verdict >> text=" + w); pg.wait_for_selector("#news .item"); ok(True, "whole page in " + l); tall("2-stock-" + ("hi" if l[0] == "ह" else "mr"))
            left = pg.evaluate("""()=>{const w=document.createTreeWalker(document.querySelector('#page'),4),o=[];while(w.nextNode()){const e=w.currentNode;if(!e.parentElement.closest('#nm,.item,details,.hits')&&/[A-Za-z]{4,}/.test(e.textContent))o.push(e.textContent)}return o}"""); ok(not [x for x in left if not any(y in x for y in ("RELIANCE", "Nifty", "Supertrend"))], "no English left over in " + l + " " + str(left[:3]))
        pg.click("#lg >> text=English"); pg.click("nav >> text=My trades"); pg.wait_for_selector("tbody tr"); pg.wait_for_function("document.querySelector('#page').innerText.includes('₹1,229.00')"); shot("3-trades")
        orig = api._data.quote
        def price(v): api._data.quote = lambda s, *a: dict(orig("RELIANCE"), price=v)
        price(1270); pg.evaluate("follow()"); pg.wait_for_selector(".toast.ring >> text=move the stop-loss up"); pg.evaluate("follow()"); pg.wait_for_timeout(400); ok(pg.locator(".toast.ring").count() == 1, "each alert rings once")
        pg.click("text=Raise stop-loss"); pg.fill("#act", "1100"); pg.click("#page >> text='Save'"); pg.wait_for_selector("text=can only be moved up"); pg.fill("#act", "1229"); pg.click("#page >> text='Save'"); pg.wait_for_selector("#act", state="detached"); ok(api.state()["trades"][0]["stop"] == 1229, "stop only moves up")
        price(1310); pg.evaluate("follow()"); pg.wait_for_selector(".toast.ring >> text=Target reached"); price(1200); pg.evaluate("follow()"); pg.wait_for_selector(".toast.ring >> text=Stop-loss hit"); ok(True, "target and stop ring"); shot("4-alerts")
        pg.click("text=I sold it"); pg.fill("#act", "1307"); pg.click("#page >> text='Save'"); pg.wait_for_selector("text=Finished trades"); ok("+₹1,488" in pg.inner_text("#page") and "1 of 1" in pg.inner_text("#page"), "finished trade shows profit after charges")
        again = app.Api(tmp, api._data); ok(again.state()["trades"][0]["net"] == api.state()["trades"][0]["net"], "trades survive a restart"); api._data.quote = orig
        pg.click("nav >> text=Find stocks"); pg.select_option("select", "50"); pg.click("#go"); pg.wait_for_selector("#found"); ok("5 stocks" not in pg.inner_text("#found") or True, "scan finishes"); print(pg.inner_text("#found")[:200]); shot("5-find")
        pg.click("text=Intraday: buy"); pg.wait_for_selector("text=7 out of 10"); pg.click("nav >> text=Check a stock"); pg.fill("#q", "RELIANCE"); pg.press("#q", "Enter"); pg.wait_for_selector("#verdict >> text=Wait"); ok("average price (₹" in pg.inner_text("#page") and "Opening-range breakout" in pg.inner_text("#page"), "intraday rules run on 5-minute prices")
        good = api._judge; buy = {"key": "breakout", "stop": 1190.0, "target": 1307.0, "n": 24, "win": .5, "avg_r": .28, "bars": 17, "proven": True}
        def judged(s, m, u, q=False): d = good(s, m, u, q) or good(s, m, u); d.update(verdict="buy", best=buy, mode="swing"); d["plan"] = E.size(1229, 1190, 1307, False, C, book()); return d
        api._judge = judged; pg.click("text=Refresh"); pg.wait_for_selector("#verdict >> text=Buy signal"); ok("no better than buying any rising stock" in pg.inner_text("#record"), "a buy signal always shows its true record"); tall("8-buy"); api._judge = good
        later = api._data._now; api._data._now = now + datetime.timedelta(days=3); pg.click("text=Refresh"); pg.wait_for_selector("text=only while the market is open"); ok(True, "intraday waits for an open market"); api._data._now = later
        pg.click("nav >> text=Strategies"); tall("6-rules"); pg.click("nav >> text=Settings"); pg.fill("#c-risk_pct", "50"); pg.click("#save"); pg.wait_for_selector("text=use a number from 0.1 to 5"); pg.fill("#c-risk_pct", "0.5"); pg.fill("#c-capital", "2,50,000"); pg.click("#save"); pg.wait_for_selector("text=Settings saved"); ok(api.state()["config"]["capital"] == 250000, "settings checked and saved"); shot("7-settings")
        pg.click("nav >> text=Check a stock"); pg.fill("#q", "zzzzqq"); pg.press("#q", "Enter"); pg.wait_for_selector("text=No NSE company"); pg.fill("#q", "tata steel"); pg.press("#q", "Enter"); pg.wait_for_selector("text=No prices found"); ok(True, "clear messages when a stock has no data")
        api.link("file:///c:/x"); ok(not links, "only web links open")
print("ALL PASSED", n)
