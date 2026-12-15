#include "llama.h"
#include <jni.h>
#include <algorithm>
#include <memory>
#include <mutex>
#include <string>
#include <vector>
#include <stdexcept>

namespace {
struct Session {
    llama_model *model = nullptr;
    llama_context *ctx = nullptr;
    std::vector<llama_token> previous;
    ~Session() {
        if (ctx) llama_free(ctx);
        if (model) llama_model_free(model);
    }
};
std::once_flag init;
std::string bytes(JNIEnv *env, jbyteArray b) {
    std::string s(env->GetArrayLength(b), 0);
    env->GetByteArrayRegion(b, 0, s.size(), reinterpret_cast<jbyte*>(s.data()));
    return s;
}
void error(JNIEnv *env, const char *message) {
    if (!env->ExceptionCheck()) env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), message);
}
}
#define METHOD(name) Java_com_jucun_core_classification_QwenEngine_##name
extern "C" JNIEXPORT jlong JNICALL METHOD(openModel)(JNIEnv *env, jobject, jbyteArray path) {
    try {
        std::call_once(init, [] { llama_backend_init(); });
        auto s = std::make_unique<Session>();
        auto mp = llama_model_default_params();
        mp.n_gpu_layers = 0;
        mp.use_mmap = true;
        s->model = llama_model_load_from_file(bytes(env, path).c_str(), mp);
        if (!s->model) return 0;
        auto cp = llama_context_default_params();
        cp.n_ctx = 8192;
        cp.n_batch = cp.n_ubatch = 128;
        cp.n_threads = cp.n_threads_batch = 4;
        s->ctx = llama_init_from_model(s->model, cp);
        return s->ctx ? reinterpret_cast<jlong>(s.release()) : 0;
    } catch (...) { return 0; }
}
// Clear document tokens and attention state before pooling the session.
extern "C" JNIEXPORT void JNICALL METHOD(reset)(JNIEnv *, jobject, jlong ptr) {
    auto &s = *reinterpret_cast<Session*>(ptr);
    llama_memory_clear(llama_get_memory(s.ctx), true);
    std::fill(s.previous.begin(), s.previous.end(), 0);
    s.previous.clear();
}
extern "C" JNIEXPORT void JNICALL METHOD(release)(JNIEnv *, jobject, jlong ptr) {
    delete reinterpret_cast<Session*>(ptr);
}
extern "C" JNIEXPORT jbyteArray JNICALL METHOD(generate)(JNIEnv *env, jobject self, jlong ptr,
        jbyteArray input, jbyteArray grammar) {
    try {
        auto &s = *reinterpret_cast<Session*>(ptr);
        auto vocab = llama_model_get_vocab(s.model);
        auto check = env->GetMethodID(env->GetObjectClass(self), "running", "()Z");
        if (!check) return nullptr;
        auto prompt = bytes(env,input);
        std::vector<llama_token> tokens(llama_n_ctx(s.ctx));
        int n = llama_tokenize(vocab, prompt.data(), prompt.size(), tokens.data(), tokens.size(), false, true);
        if (n <= 0 || n + 192 > (int)tokens.size()) return nullptr;
        tokens.resize(n);
        // Reuse the identical prefix only. Drop all KV entries following it, including generated tokens.
        int pos = 0;
        while (pos < n-1 && pos < (int)s.previous.size() && tokens[pos] == s.previous[pos]) ++pos;
        auto mem = llama_get_memory(s.ctx);
        if (!llama_memory_seq_rm(mem, 0, pos, -1)) {
            llama_memory_clear(mem,true);
            pos = 0;
        }
        s.previous.clear();
        while (pos < n) {
            if (!env->CallBooleanMethod(self,check)) return nullptr;
            int step = std::min(n-pos,128);
            if (llama_decode(s.ctx, llama_batch_get_one(tokens.data()+pos,step))) throw std::runtime_error("prefill");
            pos += step;
        }
        s.previous = std::move(tokens);
        using Sampler = std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)>;
        Sampler sampler(llama_sampler_chain_init(llama_sampler_chain_default_params()),llama_sampler_free);
        auto constraint = llama_sampler_init_grammar(vocab,bytes(env,grammar).c_str(),"root");
        if (!constraint) throw std::runtime_error("grammar");
        llama_sampler_chain_add(sampler.get(), constraint);
        llama_sampler_chain_add(sampler.get(), llama_sampler_init_greedy());
        std::string output;
        for (int i=0; i<192; ++i) {
            if (!env->CallBooleanMethod(self,check)) return nullptr;
            auto id = llama_sampler_sample(sampler.get(),s.ctx,-1);
            if (llama_vocab_is_eog(vocab,id)) break;
            char piece[512];
            int len = llama_token_to_piece(vocab,id,piece,sizeof(piece),0,false);
            if (len < 0) throw std::runtime_error("piece");
            output.append(piece,len);
            if (!output.empty() && output.back()=='}') break;
            if (llama_decode(s.ctx,llama_batch_get_one(&id,1))) throw std::runtime_error("decode");
        }
        auto result = env->NewByteArray(output.size());
        if (result) env->SetByteArrayRegion(result,0,output.size(),reinterpret_cast<const jbyte*>(output.data()));
        return result;
    } catch (...) { error(env,"Qwen CPU inference failed"); return nullptr; }
}
