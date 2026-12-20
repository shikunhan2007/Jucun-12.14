# 矩存端侧千问

基础扫描和图片文字识别都不需要下载千问。智能扫描支持从图库或文件夹读取图片文字，文字不足时保留原图，交给用户确认。快速模式不做图片文字识别。

## 两个安装包的使用方式

1. 先安装矩存，再安装同一签名的「矩存更新」。比赛演示可用 ARM64 精简主包或通用主包，二选一。更新组件只装一份。
2. 进入「我的 → 模型与更新」，点击「一键下载并安装」，确认流量与空间提示。建议使用 Wi-Fi 并预留 3 GB。深度扫描目前只支持 ARM64。
3. 系统下载管理器执行下载。完成广播和页面查询都会检查真实下载状态，系统调度校验任务。更新组件核对文件长度与 SHA-256，传递只读文件描述符，核心再校验并原子替换模型。主应用不需要 INTERNET。任务在系统资源紧张、节电、强制停止或重启后可能延迟，重新进入模型页可以核对进度。
4. 校验失败需重新下载。传输失败优先点「重试传输」，无需重复下载完好的文件。完成后自动清理本次下载副本。用户手动导入的原始文件不会删除。
5. 只安装矩存时，可以使用浏览器下载后导入，也可以直接导入已有的本地模型。当前版本只接受固定的千问模型，不检查远端新版本。ZIP 数据包会被校验与保存，不会执行其中的代码。

## 构建与验证

在工程根目录使用 JDK 17 或 Android Studio 自带的 JBR，安装 Android SDK 36。Windows 下运行

~~~powershell
.\gradlew.bat :app:testDebugUnitTest :jucun_update:testDebugUnitTest
.\gradlew.bat :app:assembleDemo :jucun_update:assembleDemo -PjucunSplits=true
~~~

demo 使用 R8 与资源收缩，通过本机调试证书签名，只供演示。两个模块须在同一环境用相同证书构建。正式分发请配置团队发布签名。主包输出在 app/build/outputs/apk/demo，更新组件在 jucun_update/build/outputs/apk/demo。常规 debug 构建仍可直接调试。签名不符请先核实旧签名和数据备份，不要直接卸载。

## 维护

* 模型为 Qwen3 1.7B Q4_K_M，本地备用文件位于 src/main/assets/qwen3-1.7b.gguf，Gradle 排除所有 GGUF，构建无需提供该文件。SHA-256 为 3d0b790534fe4b79525fc3692950408dca41171676ed7e21db57af5c65ef6ab6。分发源码时请留意单个模型超过 1 GB，可用 Git LFS 管理。替换模型时同步更新共享的 update/protocol/ModelSpec.kt 中的地址、大小和哈希，以及 QwenEngine 中的缓存名、推理适配和界面文案。
* src/main/jniLibs/arm64-v8a 已包含预编译库，常规 Gradle 构建无需安装 NDK。库来自 https://github.com/ggml-org/llama.cpp/tree/b6500 加上 src/main/cpp/bridge.cpp。使用 Android NDK r26d、CMake 3.31.6、Ninja。重建时在 app 目录下使用以下命令，将占位路径替换为对应绝对路径。

~~~sh
cmake -S src/main/cpp -B build/native -G Ninja -DCMAKE_TOOLCHAIN_FILE=<NDK>/build/cmake/android.toolchain.cmake -DLLAMA_SOURCE=<llama.cpp-b6500> -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-24 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release
cmake --build build/native --target jucun_qwen --parallel 4
cmake -E copy build/native/libjucun_qwen.so src/main/jniLibs/arm64-v8a/
~~~

* 发布版若启用 R8，请保留 com.jucun.core.classification.QwenEngine 类名及其成员，JNI 按名称查找 running()。
* 首次测试建议在 ARM64 手机开启飞行模式，用单份脱敏 DOCX 试扫。检查分类详情、正常退出后再次扫描、长文分段、存储不足和低内存提示。可移除模型验证基础扫描。请使用测试副本执行任何文件操作。
