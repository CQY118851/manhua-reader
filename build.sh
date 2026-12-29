#!/data/data/com.termux/files/usr/bin/bash
# Termux 内 APK 构建脚本：aapt2 + kotlinc + javac + d8 + apksigner
# 用法: build.sh <项目目录>   （目录下需有 AndroidManifest.xml, src/**/*.java|kt, 可选 res/ assets/）
set -e
export HOME=/data/data/com.termux/files/home
export PREFIX=/data/data/com.termux/files/usr
export PATH=$PREFIX/bin:/system/bin:/system/xbin
export TMPDIR=$PREFIX/tmp
export LANG=en_US.UTF-8
ANDROID_JAR=$HOME/android.jar
KOTLIN_STDLIB=$PREFIX/opt/kotlin/lib/kotlin-stdlib.jar
EXTRA_JARS=$HOME/jsoup.jar
PROJ=$(cd "$1" && pwd)
KS=$HOME/debug.keystore
if [ -d "$PROJ/libs" ]; then
  for j in "$PROJ"/libs/*.jar; do
    [ -f "$j" ] && EXTRA_JARS="$EXTRA_JARS:$j"
  done
fi
[ -f "$ANDROID_JAR" ] || { echo "ERROR: $ANDROID_JAR 不存在"; exit 1; }
[ -f "$PROJ/AndroidManifest.xml" ] || { echo "ERROR: $PROJ/AndroidManifest.xml 不存在"; exit 1; }
cd "$PROJ"
rm -rf build && mkdir -p build/gen build/classes build/dex build/kotlin
echo "== aapt2 link"
AAPT2_LINK_ARGS="-o build/unsigned.apk -I $ANDROID_JAR --manifest AndroidManifest.xml --java build/gen --auto-add-overlay"
if [ -d res ]; then
  aapt2 compile --dir res -o build/res.zip
  AAPT2_LINK_ARGS="$AAPT2_LINK_ARGS -R build/res.zip"
fi
if [ -d assets ]; then
  AAPT2_LINK_ARGS="$AAPT2_LINK_ARGS -A assets"
fi
aapt2 link $AAPT2_LINK_ARGS
KTS=$(find src -name '*.kt' 2>/dev/null || true)
JAVAS=$(find src -name '*.java' 2>/dev/null || true)
GEN=$(find build/gen -name '*.java' 2>/dev/null || true)
[ -n "$KTS$JAVAS$GEN" ] || { echo "ERROR: 没有源码"; exit 1; }
if [ -n "$KTS" ]; then
  echo "== kotlinc"
  if [ ! -f "$KOTLIN_STDLIB" ]; then echo "ERROR: 缺 kotlin-stdlib: $KOTLIN_STDLIB"; exit 1; fi
  kotlinc -cp "$ANDROID_JAR:$EXTRA_JARS" -d build/classes $KTS $JAVAS > build/kotlin/kotlinc.log 2>&1 || { echo "KOTLINC FAILED:"; grep -v -E "jansi|UnsatisfiedLinkError" build/kotlin/kotlinc.log | tail -30; exit 1; }
  grep -v -E "jansi|UnsatisfiedLinkError" build/kotlin/kotlinc.log | tail -5 || true
fi
echo "== javac"
javac --release 11 -classpath "$ANDROID_JAR:$EXTRA_JARS:$KOTLIN_STDLIB:build/classes" -d build/classes $JAVAS $GEN
echo "== d8"
D8IN=$(find build/classes -name '*.class')
if [ -n "$KTS" ]; then D8IN="$D8IN $KOTLIN_STDLIB"; fi
D8IN="$D8IN ${EXTRA_JARS//:/ }"
d8 --lib "$ANDROID_JAR" --release --output build/dex $D8IN
echo "== jar classes.dex"
cd build/dex
jar uf ../unsigned.apk classes.dex
cd ..
if [ ! -f "$KS" ]; then
  echo "== 生成 debug keystore"
  keytool -genkeypair -keystore "$KS" -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
echo "== apksigner"
apksigner sign --ks "$KS" --ks-pass pass:android --key-pass pass:android --out app-signed.apk unsigned.apk
echo "== OK: $PROJ/build/app-signed.apk"
ls -la "$PROJ/build/app-signed.apk"
