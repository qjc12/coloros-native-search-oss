# ColorOS 原生全局搜索增强

适用于 Android / LSPosed 的非官方模块，基于 **0.7.28**。保留 ColorOS 原生桌面下拉搜索，增加底部浏览器和小红书快捷入口、网页翻译、可选的离线词卡，以及高德地点卡。

## 使用

1. 安装自行构建的 APK，在 LSPosed 启用，只勾选 ColorOS「全局搜索」（`com.heytap.quicksearchbox`），不勾系统框架。
2. 强行停止全局搜索后从桌面下拉。避免其他模块同时修改同一搜索界面。开发基线为一加 15，不保证其他机型或系统构建。
3. 回退时禁用模块并重启全局搜索；无需清空数据。

高德卡片随输入显示，清空即隐藏；点击打开高德地图的关键词搜索，未安装时使用官方网页。无需配置高德 Key，不启动导航。欧路收藏需要自行配置欧路授权；点击收藏时提交该单词。浏览器、翻译和小红书操作会在点击时把对应输入交给所选服务。不要在 Issues 中贴密钥、授权值或私人搜索内容。

## 可选的离线词库

仓库保留词典实现、生成脚本和 ECDICT 署名，不附第三方词条数据。默认可以不带词库构建；相应离线功能没有数据，其余快捷动作不依赖词库。需要离线查词时，可从 [ECDICT 普通版](https://github.com/skywind3000/ECDICT) 自行取得 `ecdict.csv`，核对 [来源和许可](assets/ECDICT-LICENSE.txt)，在构建前生成数据：

```sh
python3 tools/build_offline_dictionary.py ecdict.csv assets/offline_words.tsv.gz
python3 tools/build_reverse_dictionary.py assets/offline_words.tsv.gz assets/reverse_words.tsv.gz --ecdict-csv ecdict.csv
python3 tools/build_dictionary_details.py assets/offline_words.tsv.gz ecdict.csv assets/word_details.tsv.gz
```

## 从源码构建

在 Linux 或 WSL 使用 JDK 17、Android SDK Platform 35、Build Tools 35.0.0、Xposed API 82（仅用于编译）、`zip`。设置 `ANDROID_HOME`、`XPOSED_API_JAR`、`KEYSTORE` 和 `APKSIGNER_KS_PASS`，然后运行 `bash build.sh`，APK 在 `build/`。

自签名用于测试。可用 `keytool -genkeypair -keystore release.jks -alias release -keyalg RSA -keysize 2048 -validity 3650` 创建专用测试密钥；密码不要提交到 Git。用不同密钥签名的 APK 不会覆盖已安装的同包名版本。

## 许可证

本项目自行编写的代码采用 [MIT](LICENSE)。项目与所提及的应用、品牌和服务没有官方关联。
