# 矩存端侧 Qwen3

扫描页提供本地 Qwen3 和快速规则。ARM64 进程默认使用 Qwen3，模型随 APK 提供，不使用电脑服务。第一次运行需要在应用私有目录中另存一份模型。现有扫描记录不会自动重算。

## 维护

* 模型为 Qwen3 1.7B Q4_K_M，文件位于 src/main/assets/qwen3-1.7b.gguf。SHA-256 为 3d0b790534fe4b79525fc3692950408dca41171676ed7e21db57af5c65ef6ab6。分发源码时请留意单个模型超过 1 GB，可用 Git LFS 管理。替换模型时同步更新 QwenEngine 中的大小、哈希、缓存名和提示模板。
* src/main/jniLibs/arm64-v8a 已包含预编译库，常规 Gradle 构建无需安装 NDK。库来自 https://github.com/ggml-org/llama.cpp/tree/b6500 加上 src/main/cpp/bridge.cpp。使用 Android NDK r26d、CMake 3.31.6、Ninja。重建时在 app 目录下使用以下命令，将占位路径替换为对应绝对路径。

~~~sh
cmake -S src/main/cpp -B build/native -G Ninja -DCMAKE_TOOLCHAIN_FILE=<NDK>/build/cmake/android.toolchain.cmake -DLLAMA_SOURCE=<llama.cpp-b6500> -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-24 -DANDROID_STL=c++_static -DCMAKE_BUILD_TYPE=Release
cmake --build build/native --target jucun_qwen --parallel 4
cmake -E copy build/native/libjucun_qwen.so src/main/jniLibs/arm64-v8a/
~~~

* 发布版若启用 R8，请保留 com.jucun.core.classification.QwenEngine 类名及其成员，JNI 按名称查找 running()。
* 首次测试建议在 ARM64 手机开启飞行模式，用单份脱敏 DOCX 试扫。检查分类详情、正常退出后再次扫描、长文分段、存储不足和低内存提示。可关闭模型开关验证快速规则模式。请使用测试副本执行任何文件操作。
