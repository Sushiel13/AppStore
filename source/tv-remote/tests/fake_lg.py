"""A pretend LG TV built on an independent WebSocket library. Prints what the remote does.

fake_lg.py [--plain] [--new] [--pin 12345678] [--yes SECONDS]
  --plain  only the old unencrypted port      --new  refuse signed manifests, like new firmware
"""
import argparse, asyncio, json, logging, pathlib, ssl, subprocess, sys, tempfile
from websockets.asyncio.server import serve
a = argparse.ArgumentParser(); a.add_argument("--plain", action="store_true"); a.add_argument("--new", action="store_true")
a.add_argument("--pin", default="24681357"); a.add_argument("--yes", type=float, default=1.0); a = a.parse_args()
logging.getLogger("websockets").setLevel(100)
KEY = "k3y-from-tv"; keys = set(); scheme, port = ("ws", 3000) if a.plain else ("wss", 3001); mains = set(); st = {"mode": "yes", "power": "Active"}
def log(*x): print(*x, flush=True)
async def main_ws(ws):
    hello = registered = False; mains.add(ws); subs = {}
    async def out(id, type="response", payload=None, **k): await ws.send(json.dumps({"type": type, "id": id, "payload": payload or {}, **k}, ensure_ascii=False))
    async def grant(id): keys.add(KEY); await out(id, "registered", {"client-key": KEY})
    pending = None
    try:
        async for raw in ws:
            m = json.loads(raw); id, uri, p = m["id"], m.get("uri", "").replace("ssap://", ""), m.get("payload", {})
            if m["type"] == "hello": hello = True; await out(id, "hello", {"deviceOS": "webOS", "deviceType": "tv", "deviceUUID": "uuid-lg-1", "deviceOSVersion": "8.0.0"}); continue
            assert hello, "hello must come first"
            if m["type"] == "register":
                man = p["manifest"]
                if a.new and "signatures" in man: log("REFUSED signed"); await out(id, "error", error="403 invalid signature"); continue
                assert "CONTROL_MOUSE_AND_KEYBOARD" in man["permissions"]
                if p.get("client-key") in keys: registered = True; await out(id, "registered", {"client-key": p["client-key"]}); continue
                await out(id, "response", {"pairingType": p["pairingType"], "returnValue": True}); log("ASKING", p["pairingType"], a.pin if p["pairingType"] == "PIN" else ""); pending = id
                if p["pairingType"] == "PROMPT":
                    await asyncio.sleep(a.yes)
                    if st["mode"] == "no": st["mode"] = "yes"; await out(id, "error", error="403 User denied access")
                    else: registered = True; await grant(id)
                continue
            if uri == "system/getSystemInfo": await out(id, payload={"modelName": "OLED55C1", "returnValue": True}); continue
            if uri == "pairing/setPin":
                if p["pin"] == a.pin: await out(id, payload={"returnValue": True}); registered = True; await grant(pending)
                else: await out(id, "error", error="403 wrong pin")
                continue
            if not registered: await out(id, "error", error="401 insufficient permissions"); continue
            if "getPointerInputSocket" in uri: await out(id, payload={"socketPath": f"{scheme}://192.0.2.9:{port}/resources/abc/netinput.pointer.sock", "returnValue": True})
            elif "getPowerState" in uri: subs["power"] = id; await out(id, payload={"state": st["power"], "returnValue": True})
            elif uri.endswith("applicationManager/getForegroundAppInfo"): subs["app"] = id; await out(id, payload={"appId": "youtube.leanback.v4", "returnValue": True})
            elif uri == "audio/getVolume": await out(id, payload={"volumeStatus": {"volume": 9, "maxVolume": 100, "muteStatus": False}, "returnValue": True})
            elif uri == "com.webos.media/getForegroundAppInfo": await out(id, payload={"foregroundAppInfo": [{"playState": "playing"}]})
            elif "registerRemoteKeyboard" in uri: subs["kb"] = id; await out(id, payload={"subscribed": True})
            elif "listLaunchPoints" in uri: await out(id, payload={"launchPoints": [{"id": "youtube.leanback.v4", "title": "YouTube"}, {"id": "netflix", "title": "Netflix"}, {"id": "in.hot", "title": "JioHotstar \"हिंदी\" \U0001f3ac"}] + [{"id": f"app{i}", "title": f"App {i}", "icon": "x" * 900} for i in range(90)]})
            elif "connectionmanager/getinfo" in uri: await out(id, payload={"wiredInfo": {"macAddress": "11:22:33:44:55:66"}, "wifiInfo": {"macAddress": "AA:BB:CC:DD:EE:FF"}})
            else:
                log("DO", uri, json.dumps(p, ensure_ascii=False)); await out(id, payload={"returnValue": True})
                if uri == "system/turnOff": await out(subs["power"], payload={"state": "Active", "processing": "Request Power Off Logo"})
                if uri.endswith("/launch") and p["id"] == "netflix": await out(subs["app"], payload={"appId": "netflix"}); await out(subs["kb"], payload={"currentWidget": {"focus": True, "contentType": "text"}})
    except Exception as e: log("ERR", repr(e)) if not type(e).__name__.startswith("Connection") else None
    finally: mains.discard(ws)
async def pointer_ws(ws):
    log("POINTER open")
    async for raw in ws:
        assert raw.endswith("\n\n"), raw
        log("PTR", " ".join(raw.split()))
async def handler(ws):
    await (pointer_ws(ws) if "pointer.sock" in ws.request.path else main_ws(ws))
async def commands():
    r = asyncio.StreamReader(); await asyncio.get_running_loop().connect_read_pipe(lambda: asyncio.StreamReaderProtocol(r), sys.stdin)
    while line := (await r.readline()).decode().strip():
        if line == "drop": [await w.close() for w in list(mains)]
        elif line == "forget": keys.clear(); [await w.close() for w in list(mains)]
        elif line == "no": st["mode"] = "no"
async def go():
    ctx = None
    if not a.plain:
        d = pathlib.Path(tempfile.mkdtemp()); subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-keyout", d / "k", "-out", d / "c", "-days", "30", "-subj", "/CN=LG webOS"], check=True, capture_output=True)
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); ctx.load_cert_chain(d / "c", d / "k")
    async with serve(handler, "0.0.0.0", port, ssl=ctx):
        log("LG READY")
        try: await commands()
        except Exception: pass
        await asyncio.Future()
asyncio.run(go())
