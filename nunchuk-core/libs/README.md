# Vendored libraries

## satochip-lib-ac09a01.jar

The `satochip-lib` module of [Satochip-Java](https://github.com/nogibi/Satochip-Java), branch
`nunchuk-integration`, commit `ac09a017b353ed836fb01ad3b9610ed619b26d7b`. Apache License 2.0.
(The previously vendored commit, `04f6a9aa0c`, was rewritten away when the branch was rebased.)

It is vendored because JitPack does not publish the `satochip-lib` module for this branch. The
Android module (`satochip-android`) only contains `NFCCardChannel`; the app has its own IsoDep
channel (`core/satochip/SatochipCardChannel.kt`), so only `satochip-lib` is needed.

Its only runtime dependency, `bcprov-jdk15to18`, is declared in `nunchuk-core/build.gradle.kts`.
The library passes its own BouncyCastle provider instance to every JCA call it makes for Satochip,
so nothing is registered with `java.security.Security`.

Rebuild (built with JDK 25; the fixed `--date` makes repeated builds byte-identical):

```bash
git clone https://github.com/nogibi/Satochip-Java.git && cd Satochip-Java
git checkout ac09a017b353ed836fb01ad3b9610ed619b26d7b
# CP: bcprov-jdk15to18-1.87.jar (Maven Central)
mkdir out && javac --release 8 -encoding UTF-8 -cp "$CP" -d out $(find satochip-lib/src/main/java -name '*.java')
cp -r satochip-lib/src/main/resources/* out/
(cd out && jar --create --file ../satochip-lib-ac09a01.jar --date=2026-11-17T08:50:14Z .)
```

SHA-256 of the committed jar:
`8ec3a26b836fe2ab7ed60b54815d264ec79811c8367b446f2c5a6e754c95e804`
