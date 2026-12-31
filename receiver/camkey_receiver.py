#!/usr/bin/env python3
"""
CamKey Receiver - turns events from the CamKey Android app into real keyboard / mouse input.

Needed only for Wi-Fi and USB modes (Bluetooth mode needs nothing on the computer).

    pip install pynput
    python camkey_receiver.py            # Wi-Fi + USB (auto adb reverse when adb is found)
    python camkey_receiver.py --port 47820 --no-adb

Protocol (one line per event, UTF-8):
    K <hid usage> <modifier bits>       key tap
    M <dx> <dy> <buttons> <wheel>       mouse report
    T <base64 utf-8 text>               type unicode text (dictation / clipboard)
    P / H ...                           ping / hello
"""
import argparse
import base64
import platform
import shutil
import socket
import subprocess
import sys
import threading
import time

try:
    from pynput.keyboard import Controller as KeyboardController, Key, KeyCode
    from pynput.mouse import Controller as MouseController, Button
except ImportError:
    print("Please install pynput first:  pip install pynput")
    sys.exit(1)

PORT = 47820
DISCOVERY_PORT = 47821
IS_WINDOWS = platform.system() == "Windows"

kb = KeyboardController()
ms = MouseController()

# HID usage -> (char, windows virtual-key). Using VK codes on Windows makes the PC's own
# keyboard layout (e.g. Persian) apply, exactly like a real keyboard.
CHARS = {}
for i in range(26):
    CHARS[0x04 + i] = (chr(ord('a') + i), ord('A') + i)
for i, ch in enumerate("1234567890"):
    CHARS[0x1E + i] = (ch, ord(ch))
CHARS.update({
    0x2D: ('-', 0xBD), 0x2E: ('=', 0xBB), 0x2F: ('[', 0xDB), 0x30: (']', 0xDD), 0x31: ('\\', 0xDC),
    0x33: (';', 0xBA), 0x34: ("'", 0xDE), 0x35: ('`', 0xC0), 0x36: (',', 0xBC), 0x37: ('.', 0xBE),
    0x38: ('/', 0xBF),
})
SPECIAL = {
    0x28: Key.enter, 0x29: Key.esc, 0x2A: Key.backspace, 0x2B: Key.tab, 0x2C: Key.space,
    0x39: Key.caps_lock, 0x4A: Key.home, 0x4B: Key.page_up, 0x4C: Key.delete, 0x4D: Key.end,
    0x4E: Key.page_down, 0x4F: Key.right, 0x50: Key.left, 0x51: Key.down, 0x52: Key.up,
}
try:
    SPECIAL[0x49] = Key.insert
except AttributeError:
    pass
for i in range(12):
    SPECIAL[0x3A + i] = getattr(Key, "f%d" % (i + 1))

MODS = [(0x01, Key.ctrl), (0x02, Key.shift), (0x04, Key.alt), (0x08, Key.cmd)]


def key_for(usage):
    if usage in SPECIAL:
        return SPECIAL[usage]
    if usage in CHARS:
        ch, vk = CHARS[usage]
        return KeyCode.from_vk(vk) if IS_WINDOWS else KeyCode.from_char(ch)
    return None


def key_tap(usage, mods):
    held = [k for bit, k in MODS if mods & bit]
    for k in held:
        kb.press(k)
    try:
        k = key_for(usage)
        if k is not None:
            kb.press(k)
            kb.release(k)
    finally:
        for k in reversed(held):
            kb.release(k)


class MouseState:
    def __init__(self):
        self.buttons = 0

    def report(self, dx, dy, buttons, wheel):
        if dx or dy:
            ms.move(dx, dy)
        for bit, btn in ((1, Button.left), (2, Button.right), (4, Button.middle)):
            was, now = self.buttons & bit, buttons & bit
            if now and not was:
                ms.press(btn)
            elif was and not now:
                ms.release(btn)
        self.buttons = buttons
        if wheel:
            ms.scroll(0, wheel)

    def release_all(self):
        self.report(0, 0, 0, 0)


def handle_client(conn, addr):
    print("[+] phone connected: %s" % addr[0])
    mouse = MouseState()
    conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    f = conn.makefile("r", encoding="utf-8", errors="ignore")
    try:
        for line in f:
            parts = line.strip().split(" ")
            if not parts or not parts[0]:
                continue
            cmd = parts[0]
            try:
                if cmd == "K":
                    key_tap(int(parts[1]), int(parts[2]))
                elif cmd == "M":
                    mouse.report(int(parts[1]), int(parts[2]), int(parts[3]), int(parts[4]))
                elif cmd == "T":
                    kb.type(base64.b64decode(parts[1]).decode("utf-8"))
            except Exception as e:  # keep going on bad lines
                print("  ! %s: %s" % (line.strip()[:40], e))
    except Exception:
        pass
    finally:
        mouse.release_all()
        conn.close()
        print("[-] phone disconnected: %s" % addr[0])


def local_ips():
    ips = set()
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ips.add(s.getsockname()[0])
        s.close()
    except Exception:
        pass
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            if not ip.startswith("127."):
                ips.add(ip)
    except Exception:
        pass
    return sorted(ips)


def broadcaster(port):
    name = socket.gethostname().replace(" ", "_") or "PC"
    msg = ("CAMKEY1 %s %d" % (name, port)).encode()
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    while True:
        for target in ["255.255.255.255"] + [ip.rsplit(".", 1)[0] + ".255" for ip in local_ips()]:
            try:
                s.sendto(msg, (target, DISCOVERY_PORT))
            except Exception:
                pass
        time.sleep(1)


def adb_reverse_loop(port):
    adb = shutil.which("adb")
    if not adb:
        print("    (USB mode: adb not found in PATH - install Android platform-tools to use the cable)")
        return
    print("    USB mode: adb found, keeping 'adb reverse tcp:%d' active" % port)
    flags = subprocess.CREATE_NO_WINDOW if IS_WINDOWS else 0
    while True:
        try:
            subprocess.run([adb, "reverse", "tcp:%d" % port, "tcp:%d" % port],
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=5, creationflags=flags)
        except Exception:
            pass
        time.sleep(3)


def main():
    ap = argparse.ArgumentParser(description="CamKey Receiver")
    ap.add_argument("--port", type=int, default=PORT)
    ap.add_argument("--no-adb", action="store_true", help="don't run adb reverse for USB mode")
    args = ap.parse_args()

    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("0.0.0.0", args.port))
    srv.listen(4)

    print("=" * 52)
    print(" CamKey Receiver is running on port %d" % args.port)
    print(" In the app: Connect -> Wi-Fi (find my computer)")
    print(" or enter one of these IPs: %s" % (", ".join(local_ips()) or "?"))
    print("=" * 52)

    threading.Thread(target=broadcaster, args=(args.port,), daemon=True).start()
    if not args.no_adb:
        threading.Thread(target=adb_reverse_loop, args=(args.port,), daemon=True).start()

    try:
        while True:
            conn, addr = srv.accept()
            threading.Thread(target=handle_client, args=(conn, addr), daemon=True).start()
    except KeyboardInterrupt:
        print("bye")


if __name__ == "__main__":
    main()
