"""Fake GMW for emulator tests (host side).

Listens on 127.0.0.1:57577, answers ACK1 to any command text, and imitates the effect of the two wireless-ADB commands
by adding/removing an `adb reverse tcp:5566` so the emulator's 127.0.0.1:5566 starts/stops accepting connections.
Usage: python tools/mock_gmw.py [adb-serial]   (default emulator-5554; refuses non-emulator serials)
"""
import re
import socket
import subprocess
import sys
import threading

SERIAL = sys.argv[1] if len(sys.argv) > 1 else "emulator-5554"
if not SERIAL.startswith("emulator-"):
    sys.exit("refusing to run against a non-emulator serial: " + SERIAL)


def adb(*args):
    return subprocess.run(["adb", "-s", SERIAL, *args], capture_output=True, text=True).stdout.strip()


def apply(command):
    if "setprop service.adb.tcp.port 5566" in command:
        print("mock: enable ->", adb("reverse", "tcp:5566", "tcp:5566") or "reverse added", flush=True)
    elif "setprop service.adb.tcp.port -1" in command:
        print("mock: disable ->", adb("reverse", "--remove", "tcp:5566") or "reverse removed", flush=True)
    elif "setprop persist.adb.tcp.port" in command:
        value = command.split("setprop persist.adb.tcp.port", 1)[1].split()[0]
        print("mock: persist ->", adb("shell", "setprop", "persist.adb.tcp.port", value) or "set " + value, flush=True)
    elif command.startswith("R=/data/media/") and "pidof adbd" in command and "netstat" in command and "setprop" not in command:
        print("mock: monitor ->", adb("shell", command) or "ran", flush=True)  # read-only report, runs for real on the emulator
    elif command.startswith("settings put global verifier_verify_adb_installs "):
        # only the verifier pair is passed through, and only to an emulator (checked at start-up)
        for part in command.split("&&"):
            key, value = part.split()[3:5]
            adb("shell", "settings", "put", "global", key, value)
        print("mock: verifier ->", command, flush=True)
    elif re.fullmatch(r"pm (grant|revoke) --user \d+ [A-Za-z0-9._]+ [A-Za-z0-9._]+", command.strip()):
        print("mock: perm ->", adb("shell", *command.split()) or command, flush=True)
    elif re.fullmatch(r"appops set --user \d+ com\.ex5\.devtool MANAGE_EXTERNAL_STORAGE allow", command.strip()):
        print("mock: appops ->", adb("shell", command.strip()) or "ok", flush=True)
    elif "pm install -r --user " in command and "/Android/data/com.ex5.devtool/files/install/pending.apk" in command and "/data/local/tmp/devtool_install.apk" in command:
        # the app's own install template (root shell on the emulator after `adb root`)
        print("mock: install ->", adb("shell", command) or "done", flush=True)
    else:
        print("mock: ignored", command, flush=True)


def handle(conn):
    with conn:
        data = conn.recv(2048).decode("utf-8", "replace")
        print("mock: got", repr(data), flush=True)
        conn.sendall(b"ACK1")
        threading.Thread(target=apply, args=(data,), daemon=True).start()


def main():
    adb("reverse", "tcp:57577", "tcp:57577")  # emulator 127.0.0.1:57577 -> this process
    server = socket.socket()
    server.bind(("127.0.0.1", 57577))
    server.listen(5)
    print("mock GMW ready on", SERIAL, flush=True)
    while True:
        conn, _ = server.accept()
        threading.Thread(target=handle, args=(conn,), daemon=True).start()


main()
