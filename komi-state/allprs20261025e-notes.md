Test build with both Detail switches.

- 调整 -> 外观 -> 详情页跟随应用主题 (default on)
- 调整 -> 外观 -> README 和发行说明: automatic load (default on); turn off to skip fetch/parse until "加载内容"
- Auth error mapping, device-code 30s polling + 60s cooldown
- Install identity/revision DB 24

This build still blocks the Detail first paint on installed-app sync and on the repo fetch; the deferred switch only removes README/release fetch/parse.

versionCode 23 / 1.9.4, DB 24, debug-keystore signed.
SHA-256: 3d7bddb21059df5355fcf63933732489dc39bc0e37803be45f65fc19f7dbf3b7