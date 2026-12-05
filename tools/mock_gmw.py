"""Fake GMW for emulator tests (host side).

Listens on 127.0.0.1:57577, answers ACK1 to any command text, and imitates the effect of the two wireless-ADB commands
by adding/removing an `adb reverse tcp:5566` so the emulator's 127.0.0.1:5566 starts/stops accepting connections.
Also runs, on the emulator only, the exact read-only System/Tasks stats scripts and the Tasks force-stop template.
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


# Exact read-only stats scripts the app builds (SysStats.script / TaskStats.script); {D} = the app's files dir.
# test/SysStatsTest and test/TaskStatsTest fail the build when these drift from the Java builders.
SYS_SCRIPT = r'''D={D};G=/sys/devices/platform/e5000000.gpu;(while [ $(($(date +%s)-$(cat $D/sys.hb 2>/dev/null||echo 0))) -le 5 ];do { grep '^cpu' /proc/stat;for c in /sys/devices/system/cpu/cpu[0-9]*;do echo "F ${c##*cpu} $(cat $c/cpufreq/scaling_cur_freq) $(cat $c/cpufreq/cpuinfo_max_freq)";done;cat $G/utilisation $G/gpuinfo;echo "GM $(cat /sys/class/devfreq/e5000000.gpu/max_freq)";for z in /sys/class/thermal/thermal_zone*;do echo "T $(cat $z/type) $(cat $z/temp)";done;} >$D/.sys.tmp 2>/dev/null;chmod 666 $D/.sys.tmp;mv $D/.sys.tmp $D/sys.txt;sleep 1;done) </dev/null >/dev/null 2>&1 &'''
TASKS_SCRIPT = r'''D={D};(I=0;echo $$>$D/.tpid;while [ $(($(date +%s)-$(cat $D/tasks.hb 2>/dev/null||echo 0))) -le 5 ]&&[ "$(cat $D/.tpid)" = $$ ];do head -1 /proc/stat>$D/.t$$;grep -H . /acct/uid_*/cpuacct.stat>>$D/.t$$;ls -d /acct/uid_*/pid_*>>$D/.t$$ 2>/dev/null;chmod 666 $D/.t$$;mv $D/.t$$ $D/tasks.txt;if [ $((I%5)) -eq 0 ];then (dumpsys activity processes|grep -F -e 'ProcessRecord{' -e lastPss=>$D/.d$I;chmod 666 $D/.d$I;mv $D/.d$I $D/tasks_ds.txt)& fi;I=$((I+1));sleep 1;done) </dev/null >/dev/null 2>&1 &'''
# Exact Log page scripts (Logcat.liveCommand / recordCommand / stopCommand); {D} = the app's files dir.
LOG_LIVE = 'L={D}/logs;(logcat -v threadtime -T 500 -f $L/live.txt -r 512 -n 1 & P=$!;echo $P>$L/.lpid;while [ $(($(date +%s)-$(cat {D}/log.hb 2>/dev/null||echo 0))) -le 5 ]&&[ "$(cat $L/.lpid)" = $P ];do chmod 666 $L/live.txt* 2>/dev/null;touch $L/.lalive;sleep 1;done;kill $P) </dev/null >/dev/null 2>&1 &'
LOG_REC = 'L={D}/logs;(logcat -v threadtime -f $L/rec.txt -r 51200 -n 3 & P=$!;echo $P>$L/.rpid;chmod 666 $L/.rpid;while kill -0 $P 2>/dev/null&&[ -f $L/.rpid ];do chmod 666 $L/rec.txt* 2>/dev/null;sleep 2;done;kill $P 2>/dev/null) </dev/null >/dev/null 2>&1 &'
LOG_STOP = 'rm -f {D}/logs/.rpid'
LOG_DIR = re.compile(r"(?:L=|rm -f )(/data/media/\d+/Android/data/com\.ex5\.devtool/files)[/;]")


def log_script(command):
    """Name of the Log page script when the command is exactly one the app builds, else None."""
    m = LOG_DIR.match(command)
    if not m:
        return None
    for name, template in (("live", LOG_LIVE), ("record", LOG_REC), ("stop", LOG_STOP)):
        if command == template.replace("{D}", m.group(1)):
            return name
    return None


# Apps page reports (AppList.listCommand / duCommand, AppDetail.command); {D} = app files dir, {T} = request tag,
# {P} = package, {U} = user. The tag gives every report a new file name (FUSE serves stale copies of reused names).
APPS_LIST = 'D={D};(rm -f $D/apps_list_*.txt;for U in 0 11;do pm list packages --user $U|sed "s/^/$U a /";pm list packages -s --user $U|sed "s/^/$U s /";pm list packages -d --user $U|sed "s/^/$U d /";done >$D/.al 2>/dev/null;chmod 666 $D/.al;mv $D/.al $D/apps_list_{T}.txt) </dev/null >/dev/null 2>&1 &'
APPS_DU = 'D={D};(rm -f $D/apps_du_*.txt;du -sk /data/user/0/* /data/user/11/* /data/user_de/0/* /data/user_de/11/* /data/media/0/* /data/media/11/* /mnt/expand/*/user/0/* /mnt/expand/*/user/11/* /mnt/expand/*/user_de/0/* /mnt/expand/*/user_de/11/* /data/app /data/dalvik-cache /data/log /data/local /data/user/10 /data/user_de/10 /data/media/10 /data/vendor /data/system /data/system_ce /data/system_de /data/misc /data/McuLog /data/kernellog /data/tombstones /data/data >$D/.du 2>/dev/null;chmod 666 $D/.du;mv $D/.du $D/apps_du_{T}.txt) </dev/null >/dev/null 2>&1 &'
APPS_DETAIL = 'D={D};(rm -f $D/app_detail_*.txt;(echo "pkg {P} user {U}";dumpsys package {P};du -sk /data/user/{U}/{P} /data/user_de/{U}/{P};du -sk /data/user/{U}/{P}/cache)>$D/.ap 2>/dev/null;chmod 666 $D/.ap;mv $D/.ap $D/app_detail_{T}.txt) </dev/null >/dev/null 2>&1 &'
TASKS_DU = 'D={D};(rm -f $D/tasks_du_*.txt;du -sk /data/user/*/* >$D/.du.tmp 2>/dev/null;chmod 666 $D/.du.tmp;mv $D/.du.tmp $D/tasks_du_{T}.txt) </dev/null >/dev/null 2>&1 &'
APPS_DIR = re.compile(r"D=(/data/media/\d+/Android/data/com\.ex5\.devtool/files);")
APPS_TAG = re.compile(r"_(\d{1,19})\.txt\) </dev/null")
APPS_DETAIL_RE = re.compile(r"\(echo \"pkg ([A-Za-z0-9._]+) user (0|11)\"")


# Clean uninstall (AppAdmin.cleanUninstallCommand); {P} = package.
CLEAN_TEMPLATE = '(pm uninstall --user 0 {P};pm uninstall --user 11 {P};rm -rf /data/media/0/Android/data/{P} /data/media/11/Android/data/{P} /data/media/0/Android/obb/{P} /data/media/11/Android/obb/{P}) </dev/null >/dev/null 2>&1 &'
CLEAN_PKG = re.compile(r"\(pm uninstall --user 0 ([A-Za-z0-9._]+);")


def clean_pkg(command):
    """Package of a clean-uninstall script the app builds exactly, else None."""
    m = CLEAN_PKG.match(command)
    if m and command == CLEAN_TEMPLATE.replace("{P}", m.group(1)):
        return m.group(1)
    return None


# USB app storage (UsbStorage). The emulator has no USB drive: the status report runs for real (it shows "no drive"),
# every state-changing sm/pm move command is only logged, never run.
USB_STATUS = 'D={D};rm -f $D/usb_*.txt;(echo adoptable $(sm has-adoptable);sm list-disks;sm list-volumes;df -k /mnt/expand/* 2>/dev/null;pm list packages -f --user 11 | grep /mnt/expand/) >$D/usb_{T}.txt 2>&1 </dev/null &'
USB_MOVE = 'D={D};rm -f $D/usb_move_*.txt;(pm move-package {P} {V} >$D/usb_move_{T}.txt 2>&1) </dev/null >/dev/null 2>&1 &'
USB_PARTITION = '(sm partition {K} private) </dev/null >/dev/null 2>&1 &'
USB_SIMPLE = re.compile(r"sm set-force-adoptable (true|false)|sm forget [0-9A-Fa-f][0-9A-Fa-f-]{7,35}")
USB_MOVE_RE = re.compile(r"D=(/data/media/\d+/Android/data/com\.ex5\.devtool/files);rm -f \$D/usb_move_\*\.txt;\(pm move-package ([A-Za-z0-9._]+) (internal|[0-9A-Fa-f][0-9A-Fa-f-]{7,35}) >\$D/usb_move_(\d{1,19})\.txt")


def usb_script(command):
    """Kind of USB script when the command is exactly one the app builds, else None."""
    d, t = APPS_DIR.match(command), re.search(r"/usb_(\d{1,19})\.txt 2>&1 </dev/null &$", command)
    if d and t and command == USB_STATUS.replace("{D}", d.group(1)).replace("{T}", t.group(1)):
        return "status"
    m = USB_MOVE_RE.match(command)
    if m and command == USB_MOVE.replace("{D}", m.group(1)).replace("{P}", m.group(2)).replace("{V}", m.group(3)).replace("{T}", m.group(4)):
        return "move"
    m = re.fullmatch(r"\(sm partition (disk:\d{1,3},\d{1,3}) private\) </dev/null >/dev/null 2>&1 &", command)
    if m:
        return "partition"
    if USB_SIMPLE.fullmatch(command.strip()):
        return "simple"
    return None


def apps_script(command):
    """Name of the Apps page report script when the command is exactly one the app builds, else None."""
    d, t = APPS_DIR.match(command), APPS_TAG.search(command)
    if not d or not t:
        return None
    fill = lambda template: template.replace("{D}", d.group(1)).replace("{T}", t.group(1))
    for name, template in (("list", APPS_LIST), ("du", APPS_DU), ("tasks du", TASKS_DU)):
        if command == fill(template):
            return name
    m = APPS_DETAIL_RE.search(command)
    if m and command == fill(APPS_DETAIL).replace("{P}", m.group(1)).replace("{U}", m.group(2)):
        return "detail"
    return None


STATS_DIR = re.compile(r"D=(/data/media/\d+/Android/data/com\.ex5\.devtool/files);")


def stats_script(command):
    """Name of the stats script when the command is exactly one the app builds, else None."""
    m = STATS_DIR.match(command)
    if not m:
        return None
    for name, template in (("system", SYS_SCRIPT), ("tasks", TASKS_SCRIPT)):
        if command == template.replace("{D}", m.group(1)):
            return name
    return None


def apply(command):
    if apps_script(command):
        # root report scripts on the emulator only (needs adb root for /data/user and /data/media)
        print("mock: apps", apps_script(command), "->", adb("shell", command) or "started", flush=True)
    elif re.fullmatch(r"pm (clear|disable-user|enable) --user (0|11) [A-Za-z0-9._]+", command.strip()):
        print("mock: app ->", adb("shell", *command.split()) or command, flush=True)
    elif re.fullmatch(r"pm uninstall -k --user (0|11) [A-Za-z0-9._]+", command.strip()) or re.fullmatch(r"pm (grant|revoke) --user (0|11) [A-Za-z0-9._]+ [A-Za-z0-9._]+", command.strip()):
        print("mock: app ->", adb("shell", command) or command, flush=True)
    elif usb_script(command) == "status":
        print("mock: usb status ->", adb("shell", command) or "started", flush=True)
    elif usb_script(command):
        print("mock: usb", usb_script(command), "(logged, not run: no USB drive on the emulator) ->", command, flush=True)
    elif clean_pkg(command):
        print("mock: clean uninstall", clean_pkg(command), "->", adb("shell", command) or "started", flush=True)
    elif command.strip() in ("setprop ctl.restart adbd", "reboot"):
        print("mock: ->", command.strip(), adb("shell", *command.split()) or "sent", flush=True)
    elif log_script(command):
        # logcat to a file in the app dir (read-only on the system), emulator only
        print("mock: log", log_script(command), "->", adb("shell", command) or "started", flush=True)
    elif stats_script(command):
        # read-only stats loop, backgrounded by the script itself; exits when the app stops its heartbeat
        print("mock: stats", stats_script(command), "->", adb("shell", command) or "started", flush=True)
    elif "setprop service.adb.tcp.port 5566" in command:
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
    elif re.fullmatch(r"am force-stop --user \d+ [A-Za-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+", command):
        # the Tasks page force-stop template only (TaskStats.forceStopCommand), emulator only
        print("mock: force-stop ->", adb("shell", *command.split()) or command, flush=True)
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
