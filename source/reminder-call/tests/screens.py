"""Opens the app's screens in a browser with a pretend phone, checks them and takes pictures. screens.py <out>  (needs Playwright)"""
import pathlib, sys
from playwright.sync_api import sync_playwright
out = pathlib.Path(sys.argv[1]); out.mkdir(parents=True, exist_ok=True)
page_file = pathlib.Path(__file__).parent.parent / "app/src/main/assets/index.html"
FAKE = """
const base=new Date(2026,11,28,14,51,20).getTime();
window.sec=(d,h,m)=>Date.UTC(2026,11,d,h,m)/1000;window.ms=(d,h,m)=>new Date(2026,11,d,h,m).getTime();
window.calls=[];
window.store={name:'',loud:true,setUp:false,checks:{notify:false,full:true,exact:true,battery:false,volume:true,maker:'xiaomi'},list:[]};
window.Phone={state:()=>JSON.stringify(store),
 parse:t=>JSON.stringify({title:'Meeting',link:'',date:'2026-12-28',hour:15,minute:0,days:0,lead:5,timed:!/milk/.test(t)}),
 when:j=>{const f=JSON.parse(j);const e=new Date(f.date+'T'+String(f.hour).padStart(2,'0')+':'+String(f.minute).padStart(2,'0')).getTime();return String(e>Date.now()?e-f.lead*6e4:0)},
 save:j=>{const f=JSON.parse(j);calls.push(['save',f]);store.list=store.list.filter(r=>r.id!==f.id);const e=new Date(f.date+'T'+String(f.hour).padStart(2,'0')+':'+String(f.minute).padStart(2,'0'));store.list.push({...f,id:f.id||'n'+store.list.length,last:'',done:0,retryAt:0,planAt:e.getTime()-f.lead*6e4,planEvent:sec(e.getDate(),e.getHours(),e.getMinutes())})},
 remove:id=>{store.list=store.list.filter(r=>r.id!==id)}, set:(n,l)=>{store.name=n.trim();store.loud=l;store.setUp=true}, test:()=>calls.push(['test']),listen:()=>calls.push(['listen']),fix:k=>calls.push(['fix',k])};
"""
bad = 0
def ok(what, cond):
    global bad
    print(("ok   " if cond else "FAIL ") + what); bad += not cond
with sync_playwright() as p:
    b = p.chromium.launch()
    c = b.new_context(viewport={"width": 360, "height": 740}, device_scale_factor=2)
    pg = c.new_page(); errs = []; pg.on("pageerror", lambda e: errs.append(str(e)))
    pg.clock.install(time="2026-12-28T14:51:20"); pg.add_init_script(FAKE)
    pg.goto(page_file.resolve().as_uri()); pg.evaluate("insets(28,16)"); pg.wait_for_timeout(200)
    def wide(): return pg.evaluate("[...document.querySelectorAll('*')].filter(e=>e.offsetParent&&e.getBoundingClientRect().right>innerWidth+1).length")
    pg.screenshot(path=out / "1-setup.png"); ok("first run opens set-up", pg.locator("#settings").is_visible()); ok("set-up fits", wide() == 0)
    pg.fill("#name", "Asha"); pg.click("#finish"); ok("name kept", pg.evaluate("store.name") == "Asha")
    pg.screenshot(path=out / "2-empty.png"); ok("empty fits", wide() == 0)
    pg.fill("#ask", "Meeting today at 3 PM"); pg.click("#go")
    pg.screenshot(path=out / "3-new.png"); ok("promise", "today at 2:55 PM, in 4 minutes." in pg.inner_text("#promise")); print("    ", pg.inner_text("#promise"))
    pg.click("text=At the time"); ok("lead changes", "3:00 PM" in pg.inner_text("#promise"))
    pg.click("text=5 min before"); pg.click("text=Choose days"); ok("days shown", pg.locator("#days").is_visible()); ok("form fits", wide() == 0)
    pg.screenshot(path=out / "4-days.png"); pg.click("#days button >> nth=0"); ok("needs a day", pg.locator("#save").is_disabled())
    pg.click("text=Once"); pg.fill("#link", "notalink"); ok("bad link", pg.locator("#save").is_disabled()); pg.fill("#link", "meet.google.com/abc")
    pg.fill("#time", "14:00"); ok("passed time", "has passed" in pg.inner_text("#promise")); pg.fill("#time", "15:00"); pg.click("#save")
    ok("link completed", pg.evaluate("calls.find(c=>c[0]=='save')[1].link") == "https://meet.google.com/abc"); ok("asks for notifications", pg.evaluate("calls.at(-1)[1]") == "notify")
    pg.evaluate("""store.checks.notify=store.checks.battery=true;const R=(t,h,m,d,l,days,x)=>store.list.push({id:t,title:t,link:'',date:'2026-12-'+d,hour:h,minute:m,lead:l,days,last:'',done:0,retryAt:0,planAt:ms(d,h,m)-l*6e4,planEvent:sec(d,h,m),...x});
      R('Take medicine',21,0,28,0,127);R('KT session with the CRM team',11,0,29,10,0);R('Team stand-up',10,15,29,5,31);R('Pay rent',11,0,31,0,0);R('Call the plumber',12,30,28,0,0,{planAt:0,done:sec(28,12,30),last:'Answered'});refresh()""")
    pg.clock.run_for(3000); pg.screenshot(path=out / "5-list.png"); ok("list fits", wide() == 0); ok("no warning", pg.locator("#warn").is_hidden())
    pg.click("text=Pay rent"); pg.click("#del"); ok("deleted", pg.locator("text=Pay rent").count() == 0); pg.click("text=Undo"); ok("undo", pg.locator("text=Pay rent").count() == 1)
    pg.click(".gear"); pg.screenshot(path=out / "6-settings.png"); pg.click("#loud"); ok("silent switch", pg.evaluate("store.loud") is False); pg.click("#test"); ok("test call", pg.evaluate("calls.at(-1)[0]") == "test")
    ok("back closes", pg.evaluate("goBack()") and not pg.evaluate("goBack()"))
    pg.click("text=KT session"); print("    ", pg.inner_text("#promise")); pg.evaluate("goBack()"); pg.click("text=Pay rent"); print("    ", pg.inner_text("#promise")); pg.evaluate("goBack()")
    pg.fill("#ask", "buy milk"); pg.click("#go"); ok("asks to check time", "check it" in pg.inner_text("#promise")); pg.evaluate("goBack()")
    pg.set_viewport_size({"width": 320, "height": 560}); pg.evaluate("""store.list[0].title='A very long reminder title about the quarterly application support handover meeting';refresh()"""); ok("small phone fits", wide() == 0); pg.screenshot(path=out / "7-small.png")
    ok("no script errors " + str(errs), not errs)
print("ALL PASSED" if not bad else f"{bad} FAILED"); sys.exit(bool(bad))
