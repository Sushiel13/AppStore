"""The real page and the real tools, in a browser, on the demo's saved prices: python3 tests/test_ui.py OUT_DIR"""
import json, pathlib, sys, tempfile
root = pathlib.Path(__file__).resolve().parent.parent; sys.path.insert(0, str(root))
import app
from playwright.sync_api import sync_playwright
out = pathlib.Path(sys.argv[1]); out.mkdir(parents=True, exist_ok=True); api = app.Api(tempfile.mkdtemp()); links = []; api._window = None
app.webbrowser.open = links.append
n = 0
def ok(c, what):
    global n; n += 1; print(("ok " if c else "FAIL ") + what)
    if not c: sys.exit(1)
with sync_playwright() as p:
    b = p.chromium.launch(); pg = b.new_context(viewport={"width": 1240, "height": 860}, timezone_id="Asia/Kolkata", locale="en-IN", color_scheme="light").new_page(); pg.set_default_timeout(30000)
    pg.on("pageerror", lambda e: ok(False, "page error %s" % e)); pg.on("console", lambda m: m.type == "error" and ok(False, m.text))
    pg.expose_function("_py", lambda name, a: getattr(api, name)(*a))
    pg.add_init_script("window.pywebview={api:new Proxy({},{get:(_,n)=>(...a)=>window._py(n,a)})}")
    pg.goto((root / "ui/index.html").as_uri()); pg.wait_for_function("window.isReady")
    shot = lambda x, full=False: (pg.evaluate("document.querySelector('main').scrollTop=0") if not full else None, pg.screenshot(path=str(out / (x + ".png"))))
    btn = lambda t: pg.get_by_role("button", name=t, exact=True)
    shot("1-start"); btn("Check entry").click(); pg.wait_for_selector("text=Type a stock symbol"); ok(True, "asks for a symbol")
    pg.click("text=Try the demo"); pg.wait_for_selector("#demo:visible"); ok("US market open" in pg.inner_text("#clock") and "1:30" in pg.inner_text("#clock"), "clock shows India time")
    ok(btn("Set stop and target").is_disabled(), "steps are locked in order"); btn("Check entry").click(); pg.wait_for_selector("text=TSLA gave an entry at $364.18"); btn("Set stop and target").click(); pg.wait_for_selector("text=Risk per share")
    ok("$358.32" in pg.inner_text("#page") and "$370.04" in pg.inner_text("#page"), "stop and target"); shot("2-plan")
    btn("Replay it 10,000 times").click(); pg.wait_for_selector("text=Close to a coin flip"); ok("29.4%" in pg.inner_text("#page") and "fired 33 times" in pg.inner_text("#page"), "odds match the original example")
    btn("Size it and check my limits").click(); pg.wait_for_selector("text=PASS"); ok("BUY 8 TSLA" in pg.inner_text("#page") and "$46.88" in pg.inner_text("#page"), "8 shares, $46.88 at risk")
    for i, y in enumerate([330, 1200]): pg.evaluate("y=>document.querySelector('main').scrollTop=y", y); pg.screenshot(path=str(out / f"3-trade-{i}.png"))
    btn("Record it").click(); pg.wait_for_selector("text=Type yes to confirm"); ok(True, "needs a typed yes"); pg.get_by_label("Type yes if you placed it").fill("yes"); btn("Record it").click(); pg.wait_for_selector("text=Recorded as placed"); ok(btn("Size it and check my limits").is_disabled(), "a placed trade can't be sized again")
    pg.click("nav >> text=Alerts"); ok(pg.locator("tbody tr").count() == 3, "stop, target and time alerts added"); btn("Check now").click(); pg.wait_for_selector(".toast.ring"); ok("Flat by close" in pg.inner_text(".toast.ring"), "alert rings"); shot("4-alerts")
    pg.select_option("select", "pct"); pg.get_by_role("textbox", name="Stock").fill("ko"); pg.get_by_role("textbox", name="Percent").fill("3"); btn("Add alert").click(); pg.wait_for_selector("text=KO moves 3% or more"); pg.locator("tr", has_text="KO moves").get_by_role("button").last.click(); pg.wait_for_selector("text=KO moves", state="detached"); ok(True, "add and remove an alert")
    pg.evaluate("document.querySelectorAll('.toast').forEach(t=>t.remove())")
    pg.click("text=Find setups"); btn("Scan").click(); pg.wait_for_selector("text=42 of 231 charts match"); ok(True, "opening-range scan"); shot("5-scan"); pg.select_option("select >> nth=0", "daily"); btn("Scan").click(); pg.wait_for_selector("text=Back above 20-day average"); ok(True, "daily scan")
    pg.click("nav >> text=News"); btn("Get news").click(); pg.wait_for_selector(".item"); shot("6-news"); pg.locator(".item a").first.click(); pg.wait_for_timeout(300); ok(links and links[0].startswith("https://"), "stories open in the browser")
    pg.click("text=Earnings"); btn("Read filings").click(); pg.wait_for_selector("text=Apple Inc."); ok("$109.42B" in pg.inner_text("#page"), "earnings"); shot("7-earnings")
    pg.click("text=Congress trades"); pg.get_by_label("Member's last name").fill("pelosi"); btn("Look up").click(); pg.wait_for_selector("text=Hon. Nancy Pelosi"); ok(True, "congress reports"); shot("8-congress")
    pg.click("nav >> text=Settings"); pg.get_by_label("Most to lose on one trade").fill("abc"); btn("Save settings").click(); pg.wait_for_selector("text=must be a number"); pg.get_by_label("Most to lose on one trade").fill("3"); btn("Save settings").click(); pg.wait_for_selector("text=Settings saved"); shot("9-settings")
    pg.click("text=Plan a trade"); btn("Start over").click(); pg.get_by_label("Stock").fill("TSLA"); btn("Check entry").click(); pg.wait_for_selector("text=gave an entry"); btn("Set stop and target").click(); pg.wait_for_selector("text=Risk per share"); btn("Size it and check my limits").click(); pg.wait_for_selector("text=No order"); ok(True, "refuses when the risk is over the limit")
    btn("Leave demo").click(); pg.wait_for_selector("#demo", state="hidden"); ok(api.state()["config"]["max_loss_per_trade_usd"] == 50 and not api.state()["alerts"], "the demo never touches the real desk")
    r = api.link("file:///c:/x"); ok(len(links) == 1, "only https links open"); ok(not api.scan("orb", "mine", "TSLA; rm")["ok"] and not api.entry("--json", "orb", "", "5m")["ok"], "bad symbols are refused")
print("ALL PASSED", n)
