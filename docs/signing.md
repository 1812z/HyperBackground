# 本地发布签名

ReleaseFast 与 Release 需要项目对应的发布证书，才能覆盖安装已有同签名版本并保留数据；Debug 使用调试签名，不能直接覆盖不同签名的版本。

将现有 PKCS#12 密钥容器保存在仓库外的本机安全目录，限制文件访问权限，并保留安全备份。绝不要将真实密钥容器、签名密码或本机配置加入 Git。Gradle 从项目根目录下被忽略的 `signing.properties` 或环境变量读取签名配置：

- `HYPERBG_KEYSTORE_PATH`：仓库外的密钥容器绝对路径（建议使用正斜杠避免 Properties 转义问题）。
- `HYPERBG_KEYSTORE_PASSWORD`：密钥库密码。
- `HYPERBG_KEY_ALIAS`：密钥别名。
- `HYPERBG_KEY_PASSWORD`：密钥密码。

```sh
./gradlew :app:assembleReleaseFast
./gradlew :app:assembleRelease
```

CI 通过受保护的 Actions secrets 注入签名材料，不依赖仓库内的密钥目录。发布前请用 Android SDK 的 `apksigner verify --print-certs` 核对安装包证书与既有发布证书一致；签名不同时不要卸载用户原应用。
