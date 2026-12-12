# Bilibili DASH 本地候选插件

这是供 iDuanJu 本地宿主回归测试使用的 **0.1.17** 候选源，不是固定订阅 Worker 的部署包。固定订阅 URL 保持不变；Worker 资源需待回归测试与独立复核通过后再部署，原始 `main.js` 不变；应用的常规插件目录也不会自动打包此候选。

`main.js` 将 Bilibili API 的 `dash.video[]` 按视频 representation 展开为多条 `format: "dash"` stream，每条配一条通过插件格式检查的音频 representation；无效音轨/视频轨会被丢弃。可用的单段 MP4 仍作为低清 fallback。清晰度名称包括 2K（`qn=100`）与 4K（`qn=120`）；是否提供对应画质仍以当前账号的 Bilibili API 回包为准，不处理付费或会员专享视频。

Android core 的集成测试会直接执行此目录中的 JavaScript，并将输出交给真实 `PluginVideo.resolve()` 映射。需要手动测试时，可由 `manifest.json` 与 `main.js` 组装 `.idjplugin` 包；测试完成前不得部署到固定订阅或 Worker。Bilibili 登录状态、画质档位及弹幕解码回归测试使用合成 HTTP 响应，不代表线上账号或真实设备验证。

纯 JavaScript 的合成回归测试可从仓库根目录运行：`node --test plugins/bilibili-public-dash/test.cjs`。
