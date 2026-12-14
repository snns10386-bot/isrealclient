Isreal Client - Fabric 26.3 (Mojang names, Java 25, Gradle 9.6, Loom 1.17). UNTESTED / not compiled.
Easiest build: generate a fresh project at fabricmc.net/develop/template for 26.3, then copy in
src/ (code + assets) and, if you want, my fabric.mod.json. Then: ./gradlew build -> jar in build/libs.
Put the jar + Fabric API 0.161.0+26.3 in your Modrinth Fabric 26.3 profile's mods folder.
If a name fails to compile, 26.x renames things often (setScreenAndShow, Hud/extractCrosshair...) - send me the error.
