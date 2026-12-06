#include <jni.h>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstring>

namespace {

int64_t parseMemValueKb(const char* line) noexcept {
    const char* p = line;
    while (*p != '\0' && (*p < '0' || *p > '9')) {
        ++p;
    }
    int64_t val = 0;
    while (*p >= '0' && *p <= '9') {
        val = val * 10 + (*p - '0');
        ++p;
    }
    return val;
}

}  // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_example_performance_NativeBridge_nativeProbe(JNIEnv*, jclass) noexcept {
    return JNI_TRUE;
}

// Returns [totalKb, availableKb, freeKb] or empty array if unreadable
JNIEXPORT jlongArray JNICALL
Java_com_example_performance_NativeBridge_nativeReadMeminfo(JNIEnv* env, jclass) noexcept {
    FILE* f = std::fopen("/proc/meminfo", "r");
    if (!f) {
        return env->NewLongArray(0);
    }
    int64_t totalKb = -1;
    int64_t availKb = -1;
    int64_t freeKb = -1;
    char buf[256];
    while (std::fgets(buf, sizeof(buf), f) != nullptr) {
        if (std::strncmp(buf, "MemTotal:", 9) == 0) {
            totalKb = parseMemValueKb(buf + 9);
        } else if (std::strncmp(buf, "MemAvailable:", 13) == 0) {
            availKb = parseMemValueKb(buf + 13);
        } else if (std::strncmp(buf, "MemFree:", 8) == 0) {
            freeKb = parseMemValueKb(buf + 8);
        }
        if (totalKb >= 0 && availKb >= 0 && freeKb >= 0) {
            break;
        }
    }
    std::fclose(f);
    jlong out[3] = {totalKb, availKb, freeKb};
    jlongArray arr = env->NewLongArray(3);
    if (arr != nullptr) {
        env->SetLongArrayRegion(arr, 0, 3, out);
    }
    return arr;
}

// Returns [busyTicks, totalTicks] from /proc/stat first cpu line, or empty if restricted
JNIEXPORT jlongArray JNICALL
Java_com_example_performance_NativeBridge_nativeReadCpuTicks(JNIEnv* env, jclass) noexcept {
    FILE* f = std::fopen("/proc/stat", "r");
    if (!f) {
        return env->NewLongArray(0);
    }
    char buf[512];
    jlongArray result = nullptr;
    if (std::fgets(buf, sizeof(buf), f) != nullptr && std::strncmp(buf, "cpu ", 4) == 0) {
        uint64_t user = 0, nice = 0, sys = 0, idle = 0, iowait = 0, irq = 0, softirq = 0, steal = 0;
        int parsed = std::sscanf(
            buf + 4,
            "%llu %llu %llu %llu %llu %llu %llu %llu",
            &user, &nice, &sys, &idle, &iowait, &irq, &softirq, &steal
        );
        if (parsed >= 4) {
            uint64_t idleAll = idle + iowait;
            uint64_t busy = user + nice + sys + irq + softirq + steal;
            uint64_t total = busy + idleAll;
            jlong out[2] = {static_cast<jlong>(busy), static_cast<jlong>(total)};
            result = env->NewLongArray(2);
            if (result != nullptr) {
                env->SetLongArrayRegion(result, 0, 2, out);
            }
        }
    }
    std::fclose(f);
    return result != nullptr ? result : env->NewLongArray(0);
}

// Micro-benchmark returning elapsed nanoseconds and checksum [elapsedNs, checksum]
JNIEXPORT jlongArray JNICALL
Java_com_example_performance_NativeBridge_nativeRunBenchmark(
    JNIEnv* env, jclass, jint iterations
) noexcept {
    const int32_t n = iterations > 0 ? iterations : 100000;
    const auto start = std::chrono::steady_clock::now();
    uint64_t acc = 0x9E3779B97F4A7C15ULL;
    for (int32_t i = 0; i < n; ++i) {
        acc ^= static_cast<uint64_t>(i) * 0xBF58476D1CE4E5B9ULL;
        acc = (acc << 13) | (acc >> 51);
        acc *= 0x94D049BB133111EBULL;
    }
    const auto end = std::chrono::steady_clock::now();
    const int64_t ns = std::chrono::duration_cast<std::chrono::nanoseconds>(end - start).count();
    jlong out[2] = {ns, static_cast<jlong>(acc & 0x7FFFFFFFFFFFFFFFLL)};
    jlongArray arr = env->NewLongArray(2);
    if (arr != nullptr) {
        env->SetLongArrayRegion(arr, 0, 2, out);
    }
    return arr;
}

}  // extern "C"
