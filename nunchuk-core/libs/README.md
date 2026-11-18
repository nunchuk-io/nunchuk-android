# Vendored libraries

## satochip-lib-04f6a9aa0c.jar

The `satochip-lib` module of [Satochip-Java](https://github.com/nogibi/Satochip-Java), branch
`nunchuk-integration`, commit `04f6a9aa0c2b6afe985ca45b30b92e278678f37f`. Apache License 2.0.

It is vendored because JitPack's build of that commit only publishes the desktop module, whose POM
points at a `satochip-lib` artifact JitPack does not serve. The Android module (`satochip-android`)
only contains `NFCCardChannel`; the app has its own IsoDep channel
(`core/satochip/SatochipCardChannel.kt`), so only `satochip-lib` is needed.

Runtime dependencies are declared in `nunchuk-core/build.gradle.kts` (`bitcoinj-core 0.16.2`, which
brings `bcprov-jdk15to18`).

Rebuild:

```bash
git clone https://github.com/nogibi/Satochip-Java.git && cd Satochip-Java
git fetch origin 04f6a9aa0c2b6afe985ca45b30b92e278678f37f && git checkout FETCH_HEAD
# CP: bitcoinj-core-0.16.2.jar, bcprov-jdk15to18-1.69.jar, guava-31.0.1-android.jar (Maven Central)
mkdir out && javac --release 8 -encoding UTF-8 -cp "$CP" -d out $(find satochip-lib/src/main/java -name '*.java')
cp -r satochip-lib/src/main/resources/* out/
(cd out && jar --create --file ../satochip-lib-04f6a9aa0c.jar --date=2026-11-11T17:21:29Z .)
```

SHA-256 of the committed jar:
`04be7659047ad5f044244fd04445aa5c5828c9df5642e777cf78fe969266754f`
