package com.example.network

object PcAgentScriptProvider {

    const val INSTALL_COMMAND = "pip install aiohttp pyautogui pyperclip pillow && python linkdesk_agent.py"

    const val WINDOWS_FIREWALL_COMMAND =
        "netsh advfirewall firewall add rule name=\"LinkDesk PC Agent\" dir=in action=allow protocol=TCP localport=8767 && netsh advfirewall firewall add rule name=\"LinkDesk Discovery\" dir=in action=allow protocol=UDP localport=8766"

    const val ADB_USB_COMMAND = "adb reverse tcp:8767 tcp:8767 && adb forward tcp:8765 tcp:8765"

    fun buildAgentScript(): String = """
#!/usr/bin/env python3
\"\"\"
LinkDesk PC Agent v2 - Cầu nối điều khiển PC & truyền tệp hai chiều qua LAN / USB
Cài đặt: pip install aiohttp pyautogui pyperclip pillow
Chạy:    python linkdesk_agent.py
Kết nối ngược sang điện thoại (tùy chọn):
         python linkdesk_agent.py --phone http://<IP-dien-thoai>:8765
\"\"\"
import argparse
import asyncio
import io
import json
import os
import platform
import socket
import subprocess
import webbrowser
from pathlib import Path
from urllib.parse import unquote

from aiohttp import web, ClientSession

try:
    import pyautogui
    pyautogui.FAILSAFE = False
    REMOTE_READY = True
except Exception as _e:
    pyautogui = None
    REMOTE_READY = False
    print(f"[Cảnh báo] Chưa bật điều khiển chuột/bàn phím ({_e}). Chạy: pip install pyautogui")

try:
    import pyperclip
except Exception:
    pyperclip = None

HTTP_PORT = int(os.environ.get("LINKDESK_PORT", "8767"))
UDP_DISCOVERY_PORT = 8766
PAIR_PIN = os.environ.get("LINKDESK_PIN", "").strip()
SAVE_DIR = Path(os.environ.get("LINKDESK_SAVE_DIR", Path.home() / "Downloads" / "LinkDesk"))
SAVE_DIR.mkdir(parents=True, exist_ok=True)
PHONE_SERVER_URL = ""

def get_all_lan_ips():
    ips = []
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        primary = s.getsockname()[0]
        s.close()
        if primary and not primary.startswith("127."):
            ips.append(primary)
    except Exception:
        pass
    try:
        hostname = socket.gethostname()
        for info in socket.getaddrinfo(hostname, None, socket.AF_INET):
            ip = info[4][0]
            if ip and not ip.startswith("127.") and ip not in ips:
                ips.append(ip)
    except Exception:
        pass
    return ips or ["127.0.0.1"]

def check_pin(request) -> bool:
    if not PAIR_PIN:
        return True
    provided = request.headers.get("X-LinkDesk-Pin", "") or request.query.get("pin", "")
    return provided.strip() == PAIR_PIN

def handle_system_action(action: str):
    sys_name = platform.system().lower()
    if action == "lock":
        if sys_name == "windows":
            subprocess.Popen(["rundll32.exe", "user32.dll,LockWorkStation"])
        elif sys_name == "darwin":
            subprocess.Popen(["pmset", "displaysleepnow"])
        else:
            subprocess.Popen(["loginctl", "lock-session"])
    elif action == "sleep":
        if sys_name == "windows":
            subprocess.Popen(["rundll32.exe", "powrprof.dll,SetSuspendState", "0,1,0"])
        elif sys_name == "darwin":
            subprocess.Popen(["pmset", "sleepnow"])
        else:
            subprocess.Popen(["systemctl", "suspend"])
    elif action == "shutdown":
        if sys_name == "windows":
            subprocess.Popen(["shutdown", "/s", "/t", "5"])
        elif sys_name == "darwin":
            subprocess.Popen(["osascript", "-e", 'tell app "System Events" to shut down'])
        else:
            subprocess.Popen(["systemctl", "poweroff"])
    elif action == "restart":
        if sys_name == "windows":
            subprocess.Popen(["shutdown", "/r", "/t", "5"])
        elif sys_name == "darwin":
            subprocess.Popen(["osascript", "-e", 'tell app "System Events" to restart'])
        else:
            subprocess.Popen(["systemctl", "reboot"])

async def handle_ping(request):
    authorized = check_pin(request)
    status = 200 if authorized else 401
    return web.json_response({
        "ok": authorized,
        "app": "linkdesk_agent",
        "name": socket.gethostname(),
        "os": platform.system(),
        "port": HTTP_PORT,
        "save_dir": str(SAVE_DIR),
        "pin_required": bool(PAIR_PIN),
        "remote_ready": REMOTE_READY,
    }, status=status)

async def handle_ws(request):
    global SAVE_DIR, PHONE_SERVER_URL
    if not check_pin(request):
        return web.json_response({"ok": False, "error": "Sai mã PIN"}, status=401)
    ws = web.WebSocketResponse(heartbeat=20.0)
    await ws.prepare(request)
    print(f"[LinkDesk] Điện thoại đã kết nối từ {request.remote}")
    await ws.send_json({
        "type": "hello",
        "pc_name": socket.gethostname(),
        "os": platform.system(),
        "save_dir": str(SAVE_DIR),
        "remote_ready": REMOTE_READY,
    })
    async for msg in ws:
        if msg.type != web.WSMsgType.TEXT:
            continue
        try:
            data = json.loads(msg.data)
        except Exception:
            continue
        t = data.get("type", "")
        if t == "ping":
            await ws.send_json({"type": "pong", "ts": data.get("ts", 0)})
        elif t == "register_phone":
            PHONE_SERVER_URL = data.get("url", "")
        elif t == "open_url":
            url = data.get("url", "")
            if url:
                webbrowser.open(url)
        elif t == "system":
            handle_system_action(data.get("action", ""))
        elif t == "set_save_dir":
            new_path = Path(os.path.expanduser(data.get("path", str(SAVE_DIR))))
            new_path.mkdir(parents=True, exist_ok=True)
            SAVE_DIR = new_path
            await ws.send_json({"type": "save_dir_updated", "path": str(SAVE_DIR)})
        elif not REMOTE_READY:
            await ws.send_json({"type": "error", "message": "PC chưa cài pyautogui. Chạy: pip install pyautogui"})
        elif t == "mouse_move":
            pyautogui.moveRel(float(data.get("dx", 0)), float(data.get("dy", 0)), _pause=False)
        elif t == "mouse_click":
            pyautogui.click(button=data.get("button", "left"), clicks=int(data.get("clicks", 1)), _pause=False)
        elif t == "mouse_down":
            pyautogui.mouseDown(button=data.get("button", "left"), _pause=False)
        elif t == "mouse_up":
            pyautogui.mouseUp(button=data.get("button", "left"), _pause=False)
        elif t == "mouse_scroll":
            pyautogui.scroll(int(data.get("dy", 0)), _pause=False)
        elif t == "type_text":
            text = data.get("text", "")
            if pyperclip and any(ord(c) > 127 for c in text):
                pyperclip.copy(text)
                mod = "command" if platform.system() == "Darwin" else "ctrl"
                pyautogui.hotkey(mod, "v")
            else:
                pyautogui.write(text, interval=0.01)
        elif t == "key_press":
            key = data.get("key", "")
            if key:
                pyautogui.press(key)
        elif t == "hotkey":
            keys = data.get("keys", [])
            if keys:
                pyautogui.hotkey(*keys)
        elif t == "media":
            mapping = {
                "play_pause": "playpause",
                "next": "nexttrack",
                "prev": "prevtrack",
                "vol_up": "volumeup",
                "vol_down": "volumedown",
                "mute": "volumemute",
            }
            mapped = mapping.get(data.get("action", ""))
            if mapped:
                pyautogui.press(mapped)
        elif t == "screenshot":
            if PHONE_SERVER_URL:
                try:
                    img = pyautogui.screenshot()
                    buf = io.BytesIO()
                    img.save(buf, format="PNG")
                    buf.seek(0)
                    async with ClientSession() as session:
                        await session.post(
                            f"{PHONE_SERVER_URL}/api/upload?filename=pc_screenshot.png&mime=image/png",
                            data=buf.getvalue(),
                        )
                    await ws.send_json({"type": "screenshot_sent"})
                except Exception as exc:
                    await ws.send_json({"type": "error", "message": str(exc)})
    print(f"[LinkDesk] Điện thoại đã ngắt kết nối ({request.remote})")
    return ws

async def handle_upload(request):
    if not check_pin(request):
        return web.json_response({"ok": False, "error": "Sai mã PIN"}, status=401)
    raw_name = unquote(request.query.get("filename", "received_file.bin"))
    safe_name = Path(raw_name).name or "received_file.bin"
    target = SAVE_DIR / safe_name
    counter = 1
    while target.exists():
        target = SAVE_DIR / f"{Path(safe_name).stem}_{counter}{Path(safe_name).suffix}"
        counter += 1
    with open(target, "wb") as f:
        async for chunk in request.content.iter_chunked(65536):
            f.write(chunk)
    print(f"[LinkDesk] Đã nhận tệp: {target}")
    return web.json_response({"ok": True, "saved_to": str(target)})

async def handle_text(request):
    if not check_pin(request):
        return web.json_response({"ok": False, "error": "Sai mã PIN"}, status=401)
    body = await request.json()
    text = body.get("text", "")
    if pyperclip and text:
        try:
            pyperclip.copy(text)
        except Exception:
            pass
    print(f"[LinkDesk] Đã nhận văn bản: {text}")
    return web.json_response({"ok": True})

async def register_with_phone(phone_url: str, phone_pin: str = ""):
    url = phone_url.strip().rstrip("/")
    if not url.startswith("http://"):
        url = "http://" + url
    ips = get_all_lan_ips()
    payload = {
        "name": socket.gethostname(),
        "ip": ips[0],
        "port": HTTP_PORT,
        "os": platform.system(),
        "save_dir": str(SAVE_DIR),
        "pin": PAIR_PIN,
    }
    headers = {"Content-Type": "application/json"}
    if phone_pin:
        headers["X-LinkDesk-Pin"] = phone_pin
    try:
        async with ClientSession() as session:
            async with session.post(f"{url}/api/pair", json=payload, headers=headers, timeout=5) as resp:
                if resp.status == 200:
                    print(f"[LinkDesk] Đã gửi yêu cầu ghép nối ngược tới điện thoại ({url})!")
                else:
                    print(f"[LinkDesk] Điện thoại phản hồi HTTP {resp.status}")
    except Exception as exc:
        print(f"[LinkDesk] Không thể gọi sang điện thoại ({url}): {exc}")

class DiscoveryProtocol(asyncio.DatagramProtocol):
    def connection_made(self, transport):
        self.transport = transport

    def datagram_received(self, data, addr):
        if data.strip() == b"LINKDESK_DISCOVER_V1":
            payload = json.dumps({
                "name": socket.gethostname(),
                "os": platform.system(),
                "port": HTTP_PORT,
                "save_dir": str(SAVE_DIR),
                "pin_required": bool(PAIR_PIN),
            }).encode("utf-8")
            self.transport.sendto(payload, addr)

async def main():
    parser = argparse.ArgumentParser(description="LinkDesk PC Agent")
    parser.add_argument("--phone", default="", help="Địa chỉ Web Portal điện thoại (VD: http://192.168.1.10:8765)")
    parser.add_argument("--phone-pin", default="", help="Mã PIN Web Portal trên điện thoại (nếu bật)")
    args = parser.parse_args()

    loop = asyncio.get_running_loop()
    try:
        await loop.create_datagram_endpoint(
            lambda: DiscoveryProtocol(),
            local_addr=("0.0.0.0", UDP_DISCOVERY_PORT),
        )
    except Exception as exc:
        print(f"[Cảnh báo] Không mở được cổng UDP quét mạng {UDP_DISCOVERY_PORT}: {exc}")

    app = web.Application(client_max_size=1024 * 1024 * 1024 * 4)
    app.router.add_get("/api/ping", handle_ping)
    app.router.add_get("/ws", handle_ws)
    app.router.add_post("/api/upload", handle_upload)
    app.router.add_post("/api/text", handle_text)

    runner = web.AppRunner(app)
    await runner.setup()
    site = web.TCPSite(runner, "0.0.0.0", HTTP_PORT)
    await site.start()

    ips = get_all_lan_ips()
    print("=" * 56)
    print(f"LinkDesk PC Agent đang chạy trên cổng {HTTP_PORT}")
    print("Các địa chỉ IP LAN của PC (nhập 1 trong các IP này trên điện thoại):")
    for ip in ips:
        print(f"  -> {ip}:{HTTP_PORT}")
    print(f"Thư mục lưu trên PC: {SAVE_DIR}")
    if platform.system() == "Windows":
        print("Nếu điện thoại báo Timeout, mở PowerShell (Admin) chạy:")
        print('  netsh advfirewall firewall add rule name="LinkDesk" dir=in action=allow protocol=TCP localport=8767')
    print("=" * 56)

    if args.phone:
        await register_with_phone(args.phone, args.phone_pin)

    await asyncio.Event().wait()

if __name__ == "__main__":
    asyncio.run(main())
""".trimIndent()
}
