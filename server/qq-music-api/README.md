# Pull Up QQ 音乐匿名 API（测试部署）

这是 Pull Up 的**匿名测试后端**部署文件，基于
[`yakult-green-tea/qq-music-api`](https://github.com/yakult-green-tea/qq-music-api)。它不配置 QQ/微信登录，也不保存会话；应用只使用搜索、歌曲详情、专辑详情、歌词和匿名播放接口。

匿名播放是否能拿到完整歌曲、以及真实音质，由 QQ 上游返回决定。上游文档明确说明匿名请求通常为 128K，不能把 `best` 或文档列出的 FLAC 当成已验证能力。Pull Up 客户端因此会在能力探测达到 320K 以前禁用 QQ 源的高音质选项。

## 部署

1. 只使用 SSH 登录服务器，复制本目录到 `/opt/pullup/qq-music-api`，并检查 `.env` 中的 `QQ_API_REF` 是审阅过的固定 release。
2. 执行：

   ```sh
   cp .env.example .env
   docker compose up -d --build
   docker compose ps
   ```

3. 让 HTTPS 反向代理仅转发下列匿名路径：

   - `/qq-api/search`
   - `/qq-api/search/hot`
   - `/qq-api/search/suggest`
   - `/qq-api/getSongInfo`
   - `/qq-api/getAlbumInfo`
   - `/qq-api/getLyric`
   - `/qq-api/getMusicPlay/`

   `/login/`、`/user/`、`/explorer` 和所有写入接口默认拒绝，不向公网暴露。

4. 在 API 真实可用之前，不要把域名写入公开 APK。使用 Gradle 属性构建测试包：

   ```powershell
   .\gradlew.bat :app:assembleDebug `
     -PqqMusicApiBaseUrl=https://music-api.example.com/qq-api/
   ```

## 验收门槛

用同一首歌连续测试搜索、详情、歌词、匿名播放和 HTTP Range。只有实际返回并能播放 **320 kbps 或更高**，才把 QQ 源标成可用；否则客户端保留网易云源，QQ 只显示“匿名音质未达标”。不要把 128K 或试听链接当作正式高音质能力。

本项目及上游均为非官方接口。请遵守音乐平台条款和当地法律；不要把会话、Cookie、播放链接或完整日志提交到仓库。
