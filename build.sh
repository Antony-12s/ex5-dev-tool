#!/usr/bin/env bash
# Build EX5 Dev Tool with the SDK tools only (no Gradle). Usage: sh build.sh
set -euo pipefail
cd "$(dirname "$0")"
# Android SDK location: set ANDROID_SDK (Git Bash style path, e.g. /c/Users/<you>/tools/android-sdk), default below.
SDK=${ANDROID_SDK:-$HOME/tools/android-sdk}
# Native Windows tools need C:/ style paths, not /c/ paths.
PLATFORM=$(cygpath -m $SDK/platforms/android-33/android.jar)
BT=$SDK/build-tools/37.0.0
OUT=out; rm -rf "$OUT"; mkdir -p "$OUT/classes" "$OUT/gen"

# JVM tests on pure logic first
PURE=app/src/main/java/com/ex5/devtool
javac -encoding UTF-8 -d "$OUT/test" $PURE/WirelessAdb.java $PURE/GmwClient.java $PURE/NetInfo.java $PURE/PinStore.java $PURE/AutoOff.java $PURE/AdbText.java $PURE/VhalCodec.java $PURE/SysFormat.java $PURE/VhalNames.java $PURE/SignalStore.java $PURE/SignalText.java $PURE/SignalCsv.java $PURE/MiniJson.java $PURE/ApvpConfig.java $PURE/ApvpCodec.java $PURE/PermSummary.java $PURE/PermCommand.java $PURE/FileOps.java $PURE/ApkInstall.java $PURE/WebShare.java $PURE/VhalStream.java $PURE/ApvpStream.java $PURE/Watchdog.java $PURE/AdbMonitor.java $PURE/RemoteCode.java $PURE/RemoteFilter.java $PURE/RemoteIdentity.java $PURE/RemoteGate.java test/WirelessAdbTest.java test/GmwClientTest.java test/PinStoreTest.java test/LiveLogicTest.java test/SignalLogicTest.java test/ApvpLogicTest.java test/ApvpStreamTest.java test/PermCommandTest.java test/FileShareTest.java test/WatchdogTest.java test/AdbMonitorTest.java test/RemoteCodeTest.java test/RemoteFilterTest.java test/RemoteIdentityTest.java test/RemoteGateTest.java test/FileCardTest.java $PURE/AdaptSource.java test/AdaptSourceTest.java test/ReadOnlyPolicyTest.java $PURE/SysStats.java test/SysStatsTest.java $PURE/TaskStats.java $PURE/Logcat.java test/TaskStatsTest.java test/TaskSortTest.java test/LogcatTest.java $PURE/Motion.java test/MotionTest.java $PURE/RemoteLimit.java test/RemoteLimitTest.java $PURE/AppAdmin.java $PURE/DriveState.java test/AppAdminTest.java $PURE/AppList.java $PURE/AppDetail.java $PURE/AppExport.java $PURE/UsbStorage.java test/UsbStorageTest.java test/AppListTest.java test/AppDetailTest.java test/AppScriptsTest.java $PURE/AboutInfo.java test/AboutInfoTest.java $PURE/FilesText.java $PURE/RemoteText.java $PURE/RiskyText.java test/PageTextTest.java $PURE/LoadSpinnerMath.java $PURE/LoadTiming.java $PURE/LoadSkeletonMath.java $PURE/LoadLineMath.java $PURE/LoadTraceMath.java $PURE/LoadRadarMath.java $PURE/LoadCountdownMath.java $PURE/LoadStepsMath.java $PURE/LoadCursorMath.java $PURE/LoadPlan.java test/LoadTimingTest.java test/LoadSpinnerMathTest.java test/LoadSkeletonMathTest.java test/LoadLineMathTest.java test/LoadTraceMathTest.java test/LoadRadarMathTest.java test/LoadCountdownMathTest.java test/LoadStepsMathTest.java test/LoadCursorMathTest.java test/LoadPlanTest.java $PURE/RiskySend.java test/RiskySendTest.java $PURE/KeepAwake.java test/KeepAwakeTest.java test/KeepAwakeCommandTest.java
# test-only fakes of the car's ecarx adapt API (never compiled into the app or the APK)
javac -encoding UTF-8 -d "$OUT/fake" $(find test/fake -name '*.java')
java -cp "$OUT/test" com.ex5.devtool.WirelessAdbTest
java -cp "$OUT/test" com.ex5.devtool.GmwClientTest
java -cp "$OUT/test" com.ex5.devtool.PinStoreTest
java -cp "$OUT/test" com.ex5.devtool.LiveLogicTest
java -cp "$OUT/test" com.ex5.devtool.SignalLogicTest
java -cp "$OUT/test" com.ex5.devtool.ApvpLogicTest
java -cp "$OUT/test" com.ex5.devtool.ApvpStreamTest
java -cp "$OUT/test" com.ex5.devtool.PermCommandTest
java -cp "$OUT/test" com.ex5.devtool.FileShareTest
java -cp "$OUT/test" com.ex5.devtool.WatchdogTest
java -cp "$OUT/test" com.ex5.devtool.AdbMonitorTest
java -cp "$OUT/test" com.ex5.devtool.RemoteCodeTest
java -cp "$OUT/test" com.ex5.devtool.RemoteLimitTest
java -cp "$OUT/test" com.ex5.devtool.RemoteFilterTest
java -cp "$OUT/test" com.ex5.devtool.RemoteIdentityTest
java -cp "$OUT/test" com.ex5.devtool.RemoteGateTest
java -cp "$OUT/test" com.ex5.devtool.FileCardTest
java -cp "$OUT/test" com.ex5.devtool.AdaptSourceTest "$OUT/fake"
java -cp "$OUT/test" com.ex5.devtool.ReadOnlyPolicyTest app/src/main/java
java -cp "$OUT/test" com.ex5.devtool.SysStatsTest
java -cp "$OUT/test" com.ex5.devtool.TaskStatsTest
java -cp "$OUT/test" com.ex5.devtool.TaskSortTest
java -cp "$OUT/test" com.ex5.devtool.AppAdminTest
java -cp "$OUT/test" com.ex5.devtool.AppListTest
java -cp "$OUT/test" com.ex5.devtool.UsbStorageTest
java -cp "$OUT/test" com.ex5.devtool.AppDetailTest
java -cp "$OUT/test" com.ex5.devtool.AppScriptsTest
java -cp "$OUT/test" com.ex5.devtool.LogcatTest
java -cp "$OUT/test" com.ex5.devtool.MotionTest
java -cp "$OUT/test" com.ex5.devtool.AboutInfoTest
java -cp "$OUT/test" com.ex5.devtool.PageTextTest
java -cp "$OUT/test" com.ex5.devtool.LoadTimingTest
java -cp "$OUT/test" com.ex5.devtool.LoadSpinnerMathTest
java -cp "$OUT/test" com.ex5.devtool.LoadSkeletonMathTest
java -cp "$OUT/test" com.ex5.devtool.LoadLineMathTest
java -cp "$OUT/test" com.ex5.devtool.LoadTraceMathTest
java -cp "$OUT/test" com.ex5.devtool.LoadRadarMathTest
java -cp "$OUT/test" com.ex5.devtool.LoadCountdownMathTest
java -cp "$OUT/test" com.ex5.devtool.LoadStepsMathTest
java -cp "$OUT/test" com.ex5.devtool.LoadCursorMathTest
java -cp "$OUT/test" com.ex5.devtool.LoadPlanTest
java -cp "$OUT/test" com.ex5.devtool.RiskySendTest
java -cp "$OUT/test" com.ex5.devtool.KeepAwakeTest
java -cp "$OUT/test" com.ex5.devtool.KeepAwakeCommandTest

"$BT/aapt2" compile --dir app/res -o "$OUT/res.zip"
# About page: commit and build time, read by the app from assets (file is not committed)
COMMIT=$(git rev-parse --short HEAD 2>/dev/null || echo unknown)
if [ -n "$(git status --porcelain 2>/dev/null)" ]; then COMMIT="$COMMIT-dirty"; fi
printf 'commit=%s\nbuilt=%s\n' "$COMMIT" "$(date '+%Y-%m-%d %H:%M')" > app/assets/build_info.txt
"$BT/aapt2" link -o "$OUT/base.apk" -I "$PLATFORM" -A app/assets "$OUT/res.zip" --java "$OUT/gen" --manifest app/AndroidManifest.xml --min-sdk-version 30 --target-sdk-version 33
ZXING=$(cygpath -m libs/core-3.5.3.jar)
javac -encoding UTF-8 --release 11 -cp "$PLATFORM;$ZXING" -d "$OUT/classes" $(find app/src/main/java "$OUT/gen" -name '*.java')
# d8 gets one jar, not every .class on the command line: cmd.exe stops at about 8 KB ("The input line is too long").
(cd "$OUT/classes" && jar cf ../classes-in.jar .)
"$BT/d8.bat" --min-api 30 --lib "$PLATFORM" --output "$OUT" "$OUT/classes-in.jar" "$ZXING"
python - <<'PY'
import zipfile
with zipfile.ZipFile("out/base.apk", "a") as apk:
    apk.write("out/classes.dex", "classes.dex")
    for abi in ("arm64-v8a", "x86_64"):
        apk.write("app/src/main/jniLibs/%s/libtailcat.so" % abi, "lib/%s/libtailcat.so" % abi)
PY
"$BT/zipalign.exe" -f -p 4 "$OUT/base.apk" "$OUT/aligned.apk"
KS="$HOME/.android/debug.keystore"
"$BT/apksigner.bat" sign --ks "$(cygpath -m "$KS")" --ks-pass pass:android --ks-key-alias androiddebugkey --out "$OUT/devtool-debug.apk" "$OUT/aligned.apk"
"$BT/apksigner.bat" verify "$OUT/devtool-debug.apk"
echo "built $OUT/devtool-debug.apk"
