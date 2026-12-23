"""Live check, for information: real sources, a few companies and a full Nifty 500 search."""
import pathlib, sys, tempfile, time
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent.parent))
import app
a = app.Api(tempfile.mkdtemp()); m = a.market(); print("market", m)
for s in ("RELIANCE", "SBIN", "INFY", "M&M", "TATASTEEL"):
    for mode in ("swing", "intraday"):
        r = a.stock(s, mode); d = r.get("stock"); print(s, mode, d["verdict"] if d else r, [w["code"] for w in d["why"]] if d else "")
    c = a.company(s); k = c.get("company") or {}; print("   cap", k.get("market_cap"), "pe", k.get("pe"), "results", k.get("results_date"), "quarters", k.get("quarters", c)[-2:] if k else c, "years", k.get("years", [])[-1:])
for l in ("en", "hi", "mr"): r = a.news("SBIN", l); print("news", l, len(r.get("news", [])), r.get("error"))
for n, mode in ((500, "swing"), (100, "intraday")):
    t = time.time(); print(a.scan(n, mode))
    while a.scan_status()["scan"]["running"] and time.time() - t < 420: time.sleep(1)
    j = a.scan_status()["scan"]; print("SCAN", n, mode, "%.0fs" % (time.time() - t), "done", j["done"], "failed", j["failed"], j.get("error"), j.get("detail"))
    for d in j.get("found", [])[:14]: b = d["best"]; p = d["plan"]; print("  %-11s %-5s %-10s n=%d win=%.0f%% avgR=%.2f price=%.1f stop=%.1f target=%.1f qty=%d profit=%.0f loss=%.0f %s" % (d["symbol"], d["verdict"], b["key"], b["n"], (b["win"] or 0) * 100, b["avg_r"] or 0, d["price"], b["stop"], b["target"], p["qty"], p.get("profit", 0), p.get("loss", 0), p["blocks"]))
