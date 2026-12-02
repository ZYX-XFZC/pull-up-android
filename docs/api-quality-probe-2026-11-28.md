# API 音质探测记录

探测时间：2026-11-28 至 2026-11-29（Asia/Shanghai）。追加使用 MeTing 搜索返回的有效曲目 `2104034295` 交叉检查。探测仅读取 API 元数据，并对成功的播放直链发送 4 KiB Range 请求；没有完整下载歌曲。

## 播放地址 API

| API | 请求 | 结果 | 音质字段 |
| --- | --- | --- | --- |
| AWUP | `/song/url/v1?id=2104034295&level={standard,higher,exhigh}` | `code=200`；三档分别返回 `standard`、`higher`、`exhigh`，`br` 分别为 128、192、320 kbps，格式均为 MP3 | 有 `level`、`br`、`size` |
| AWUP 高阶请求 | 同上，`level=lossless/hires/jyeffect/sky/jymaster` | 全部返回 `code=200`，但实际 `level=exhigh`、`br≈320 kbps`，文件大小与 exhigh 相同 | 服务端降档，不能标为无损或更高 |
| MeTing | `/meting/?server={server}&type=url&id={id}` | 多首有效歌曲返回 302 CDN MP3 直链；`186016` 返回空响应 | 无 `level` / `br`，只能确认“有直链” |
| vkeys v2 | `/v2/music/netease?id={id}&quality=1..9` | 搜索 `word=晴天` 可返回曲目；当前公共实例对 `quality>3` 返回“quality 必须小于等于 3”，且多首实测播放查询返回 `code=500` 或 `url=null`。正确的播放字段是 `data.url`；`data.link` 是歌曲页面 | 当前没有可播直链，不能确认可获取的最高音质；文档上限 `quality=9`（Master）不等于实测可播 |
| 网易云官方 | `/song/media/outer/url?id=186016.mp3` | 返回 302 | 无 `level`，未确认更高档位 |
| 元数据 API | `/song/detail?ids=186016` | `code=200`，确认 ID 对应周杰伦《晴天》；搜索接口也返回有效曲目 | 不提供播放音质 |

## 音质结论

当前已验证最高档为 **AWUP exhigh MP3，320 kbps**。请求 `lossless`、Hi-Res、空间音频或母带都会被 AWUP 降至相同的 exhigh MP3，因此这些选项已从音质列表删除。vkeys v2 参数映射保留文档的 `quality=1..9`，客户端会在公共实例拒绝高档参数时重试 `quality=3`，但不会把 192 kbps 标成 320 kbps；由于本次 vkeys 测试未得到可播 URL，vkeys 音质菜单仍保持关闭。自动模式以可验证的实际回包档位显示音质。

`standard`、`higher`、`exhigh` 是本轮 AWUP 实测返回的可选档位，不代表所有歌曲都一定支持；如果服务端下调，播放器按实际回包显示。

## MeTing 搜索

Android 客户端请求 `type=search`、`id=<关键词>` 和 `limit`，并解析 `name/artist/url/pic/lrc` 数组。2026-11-29 公共 qijieya 端点已返回有效结果；自托管适配器仍位于 `server/meting-search/`，可用 `-PmetingSearchApiBaseUrl=https://<域名>/meting/` 指向。
