"""Runs the remote's screen in a phone-sized browser with a pretend TV bridge."""
import json, pathlib, sys
from playwright.sync_api import sync_playwright
root = pathlib.Path(__file__).resolve().parent.parent
out = pathlib.Path(sys.argv[1]); out.mkdir(exist_ok=True, parents=True)
STUB = """window.log=[];window.TV=new Proxy({},{get:(_,n)=>(...a)=>{if(n!=='buzz')log.push([n,...a].join(' '))}});"""
TVS = [{"host": "192.168.1.20", "name": "Living Room TV", "cert": "x"}, {"host": "192.168.1.31", "name": "Bedroom TV", "cert": "y"}]
n = 0
def ok(c, what):
    global n; n += 1
    print(("ok " if c else "FAIL ") + what)
    if not c: sys.exit(1)
with sync_playwright() as p:
    b = p.chromium.launch()
    for (w, h) in [(360, 592), (412, 860)]:
        def page(tvs):
            pg = b.new_context(viewport={"width": w, "height": h}, device_scale_factor=2, has_touch=True).new_page()
            pg.on("pageerror", lambda e: ok(False, "page error " + str(e)))
            pg.add_init_script(STUB); pg.goto((root / "app/src/main/assets/index.html").as_uri())
            tell(pg, t="init", tvs=tvs, current=tvs[0]["host"] if tvs else "", volumeKeys=True, buzz=True, pad=False, apps="")
            return pg
        def tell(pg, **m): pg.evaluate("m=>onTv(m)", m)
        def shot(pg, name): pg.wait_for_timeout(250); pg.screenshot(path=str(out / f"{name}-{w}.png"))
        def log(pg): r = pg.evaluate("log.splice(0)"); return r
        pg = page([]); shot(pg, "1-search")
        tell(pg, t="found", host="192.168.1.20", name="Living Room TV", service="Living Room TV", mac=""); tell(pg, t="found", host="192.168.1.31", name="", service="", mac="")
        shot(pg, "2-found"); log(pg); pg.click("text=Living Room TV"); ok(log(pg) == ["stopScan" for _ in []] + ["pair 192.168.1.20 Living Room TV Living Room TV  "], "tap a TV to pair")
        tell(pg, t="pair", s="code")
        for c in "1A4": pg.click(f".hex >> text='{c}'")
        shot(pg, "3-code")
        for c in "F0B": pg.click(f".hex >> text='{c}'")
        ok("code 1A4F0B" in log(pg), "code is sent after 6 characters")
        tell(pg, t="pair", s="wrong"); ok(pg.is_visible("text=doesn't match"), "wrong code message"); tell(pg, t="pair", s="expired"); shot(pg, "4-expired")

        pg = page(TVS); tell(pg, t="state", s="CONNECTING"); log(pg); pg.click("[aria-label='Volume up']"); ok(log(pg) == [], "no keys while connecting")
        tell(pg, t="state", s="CONNECTED"); tell(pg, t="device", voice=True); tell(pg, t="power", on=True); tell(pg, t="app", id="com.netflix.ninja"); tell(pg, t="volume", level=18, max=100, muted=False)
        pg.wait_for_timeout(3000); shot(pg, "5-remote")
        ok(pg.evaluate("[...document.querySelectorAll('#remote button')].every(b=>{const r=b.getBoundingClientRect(),n=document.querySelector('nav').getBoundingClientRect();return r.top>=0&&r.bottom<=n.top&&r.left>=0&&r.right<=innerWidth&&b.scrollWidth<=b.clientWidth+1})"), "every key fits on the screen")
        r = pg.evaluate("(()=>{const r=ring.getBoundingClientRect();return [r.left,r.top,r.width]})()"); x, y, s = r
        for dx, dy, k in [(.5, .1, 19), (.5, .9, 20), (.1, .5, 21), (.9, .5, 22), (.5, .5, 23), (.22, .3, 21), (.3, .2, 19)]:
            pg.mouse.click(x + s * dx, y + s * dy); ok(log(pg) == [f"key {k} 3"], f"ring at {dx},{dy} sends {k}")
        for lbl, k in [("Volume up", 24), ("Volume down", 25), ("Channel up", 166), ("Channel down", 167), ("Previous", 88), ("Rewind", 89), ("Play or pause", 85), ("Fast forward", 90), ("Next", 87), ("Power", 26)]:
            pg.click(f"[aria-label='{lbl}']"); ok(log(pg) == [f"key {k} 3"], f"{lbl}")
        for lbl, k in [("Back", 4), ("Home", 3), ("Mute", 164), ("Source", 178), ("Settings", 176), ("Menu", 82)]:
            pg.click(f"#remote >> text='{lbl}'"); ok(log(pg) == [f"key {k} 3"], lbl)
        pg.mouse.move(x + s / 2, y + s / 2); pg.mouse.down(); pg.wait_for_timeout(600); pg.mouse.up(); ok(log(pg) == ["key 23 1", "key 23 2"], "holding OK is a long press")
        pg.mouse.move(x + s / 2, y + s * .1); pg.mouse.down(); pg.wait_for_timeout(900); pg.mouse.up(); pg.wait_for_timeout(300); c = len(log(pg)); ok(4 <= c <= 7, f"holding an arrow repeats ({c})"); pg.wait_for_timeout(300); ok(log(pg) == [], "and stops when released")
        m = pg.locator("#mic").bounding_box(); pg.mouse.move(m["x"] + 20, m["y"] + 20); pg.mouse.down(); tell(pg, t="voice", s="listening"); shot(pg, "6-voice"); pg.mouse.up(); ok(log(pg) == ["voice true", "voice false"], "hold to talk")
        pg.click("#swap"); shot(pg, "7-pad"); log(pg); q = pg.locator("#pad").bounding_box(); cx, cy = q["x"] + q["width"] / 2, q["y"] + q["height"] / 2
        pg.mouse.click(cx, cy); ok(log(pg) == ["key 23 3"], "touchpad tap"); pg.mouse.move(cx, cy); pg.mouse.down(); pg.mouse.move(cx + 100, cy + 5, steps=20); pg.mouse.up(); ok(log(pg) == ["key 22 3"] * 2, "touchpad swipe right"); pg.click("#swap"); log(pg)
        pg.click("text=Numbers"); shot(pg, "8-numbers")
        for i in range(10): pg.click(f"#nums >> text='{i}'"); ok(log(pg) == [f"key {7 + i} 3"], f"number {i}")
        for lbl, k in [("Guide", 172), ("HDMI 1", 243), ("Subtitles", 175)]: pg.click(f"#more >> text='{lbl}'"); ok(log(pg) == [f"key {k} 3"], lbl)
        pg.click("[aria-label=Blue]"); ok(log(pg) == ["key 186 3"], "blue key")
        pg.click("nav >> text=Apps"); shot(pg, "9-apps"); pg.click("text=YouTube"); ok(log(pg) == ["open https://www.youtube.com"], "open YouTube")
        tell(pg, t="app", id="com.mxtech.videoplayer.television"); pg.click("text=Add app"); shot(pg, "10-add"); pg.click("text=open on the TV now"); ok("com.mxtech.videoplayer.television" in log(pg)[0], "add the app that is open on the TV")
        pg.click("#edit"); pg.click("[aria-label='Remove Netflix']"); ok(pg.locator(".app >> text=Netflix").count() == 0, "remove an app"); shot(pg, "11-edit"); pg.click("#edit"); log(pg)
        tell(pg, t="field", label="Search", value=""); ok(pg.is_visible("#txt"), "text box opens by itself"); pg.fill("#txt", "नई मूवी"); pg.wait_for_timeout(2900); shot(pg, "12-type"); pg.press("#txt", "Enter"); ok(log(pg) == ["text नई मूवी"], "text is sent")
        ok(pg.evaluate("goBack()") and pg.is_visible("#ring") and not pg.evaluate("goBack()"), "Android back button")
        pg.click("#who"); tell(pg, t="scanDone"); shot(pg, "13-tvs"); log(pg); pg.click("text=Bedroom TV"); ok(log(pg) == ["stopScan", "use 192.168.1.31"], "switch TV")
        tell(pg, t="state", s="RETRYING"); log(pg); pg.click("#power"); ok(log(pg) == ["wake"], "power wakes a sleeping TV"); tell(pg, t="waking", known=True); shot(pg, "14-retry")
        tell(pg, t="state", s="NEEDS_PAIRING"); shot(pg, "15-again"); log(pg); pg.click(".tv >> text=Living Room TV"); ok(log(pg)[-1].startswith("pair 192.168.1.20"), "pair again")
        # ---- LG ----
        pg = page([]); tell(pg, t="found", host="192.168.1.40", name="LG OLED55C1", service="u1", mac="", kind="lg"); log(pg); pg.click("text=LG OLED55C1")
        ok(log(pg)[-1] == "pair 192.168.1.40 LG OLED55C1 u1  lg", "tap an LG TV to pair"); tell(pg, t="pair", s="prompt"); shot(pg, "20-lg-prompt")
        pg.click("text=Use a PIN"); ok(log(pg)[-1] == "pair 192.168.1.40 LG OLED55C1 u1  lgpin", "PIN instead"); tell(pg, t="pair", s="pin")
        for c in "24681350": pg.click(f".hex >> text='{c}'")
        pg.click("#panel >> text='Delete'"); pg.click(".hex >> text='7'"); shot(pg, "21-lg-pin"); log(pg); pg.click("text='Pair'"); ok(log(pg) == ["code 24681357"], "PIN is sent"); tell(pg, t="pair", s="wrongpin"); ok(pg.is_visible("text=PIN doesn't match"), "wrong PIN message"); tell(pg, t="pair", s="refused"); ok(pg.is_visible("text=didn't allow it"), "refused message")
        pg = page([{"host": "192.168.1.40", "name": "LG OLED55C1", "kind": "lg"}]); tell(pg, t="state", s="CONNECTED"); tell(pg, t="tvApps", apps=[["youtube.leanback.v4", "YouTube"], ["netflix", "Netflix"], ["in.hot", "JioHotstar"], ["com.webos.app.browser", "Web Browser"], ["com.webos.app.hdmi1", "HDMI 1"]]); tell(pg, t="app", id="youtube.leanback.v4"); tell(pg, t="volume", level=9, max=100, muted=False); shot(pg, "22-lg-remote")
        ok(pg.inner_text("#st") == "YouTube" and not pg.is_visible("#mic") and pg.is_visible("text=Exit"), "LG keys shown"); log(pg)
        ok(pg.evaluate("[...document.querySelectorAll('#remote button')].filter(b=>b.offsetParent).every(b=>{const r=b.getBoundingClientRect(),n=document.querySelector('nav').getBoundingClientRect();return r.top>=0&&r.bottom<=n.top&&b.scrollWidth<=b.clientWidth+1})"), "every LG key fits")
        for lbl, k in [("Exit", 111), ("Stop", 86)]: pg.click(f"#remote >> text='{lbl}'"); ok(log(pg) == [f"key {k} 3"], lbl)
        pg.click("#swap"); log(pg); shot(pg, "23-lg-pad"); q = pg.locator("#pad").bounding_box(); cx, cy = q["x"] + q["width"] / 2, q["y"] + q["height"] / 2
        pg.mouse.click(cx, cy); ok(log(pg) == ["click"], "pointer click"); pg.mouse.move(cx, cy); pg.mouse.down(); pg.mouse.move(cx + 80, cy - 30, steps=8); pg.wait_for_timeout(100); pg.mouse.up(); g = log(pg)
        ok(all(x.startswith("move ") for x in g) and sum(int(x.split()[1]) for x in g) > 80 and sum(int(x.split()[2]) for x in g) < -30, "pointer follows the finger")
        pg.evaluate("""([x,y])=>{const f=(t,id,dy)=>pad.dispatchEvent(new PointerEvent(t,{pointerId:id,clientX:x+id*20,clientY:y+dy,bubbles:true}));pad.setPointerCapture=()=>{};f('pointerdown',11,0);f('pointerdown',12,0);for(let d=10;d<=100;d+=10){f('pointermove',11,d);f('pointermove',12,d)}}""", [cx - 200, cy - 60]); pg.wait_for_timeout(100); g = log(pg); ok(g and all(x.startswith("scroll ") for x in g), "two fingers scroll")
        pg.evaluate("[11,12].forEach(i=>pad.dispatchEvent(new PointerEvent('pointerup',{pointerId:i})))"); ok(log(pg) == [], "and don't click")
        pg.click("nav >> text=Apps"); shot(pg, "24-lg-apps"); pg.click("text=Web Browser"); ok(log(pg) == ["open com.webos.app.browser"], "open an app from the TV's own list"); ok(not pg.is_visible("#edit"), "no editing needed")
        pg.click("text=Numbers"); shot(pg, "25-lg-numbers"); pg.click("text=CH list"); ok(log(pg) == ["key 229 3"], "channel list")
    print("ALL PASSED", n)
