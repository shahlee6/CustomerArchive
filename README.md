# 客户档案（Android）

按参考图制作的简约黑白客户资料管理 App。

## 当前功能
- 双列客户卡片列表、姓名搜索
- 从相册选择客户照片
- 新增、编辑、删除客户
- 自定义标签名称和标签内容，可无限添加
- 客户文字说明
- SQLite 本地保存，离线可用

## 构建 APK
推荐使用 GitHub Actions：
1. 将整个项目上传到 GitHub 仓库。
2. 添加 `.github/workflows/build.yml`（项目已附带）。
3. 在 Actions 中运行 `Build Android APK`。
4. 在运行结果的 Artifacts 下载 `CustomerArchive-debug-apk`。

也可在 Android Studio 打开项目并执行 `Build > Build APK(s)`。
