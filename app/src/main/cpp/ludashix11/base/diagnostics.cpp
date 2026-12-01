#include "base/diagnostics.h"

#include <android/log.h>

#include <atomic>
#include <deque>
#include <mutex>

namespace ludashi::diagnostics {

namespace {
// Optional copy of recent messages for the app's performance log (logcat is not part of the
// log file users send). Bounded; only active while capture is enabled.
std::atomic<bool> capturing{false};
std::mutex captureLock;
std::deque<std::string> captured;
constexpr size_t kMaxCaptured = 256;
}

void Emit(Severity severity, const char* message) {
    int priority = ANDROID_LOG_INFO;
    if (severity == Severity::Warning) priority = ANDROID_LOG_WARN;
    if (severity == Severity::Error) priority = ANDROID_LOG_ERROR;
    __android_log_write(priority, "LudashiX11", message);
    if (capturing.load(std::memory_order_relaxed)) {
        std::lock_guard lock(captureLock);
        if (captured.size() >= kMaxCaptured) captured.pop_front();
        captured.emplace_back(message);
    }
}

void SetCapture(bool enabled) {
    capturing.store(enabled, std::memory_order_relaxed);
    if (!enabled) {
        std::lock_guard lock(captureLock);
        captured.clear();
    }
}

std::vector<std::string> TakeCaptured() {
    std::lock_guard lock(captureLock);
    std::vector<std::string> result(std::make_move_iterator(captured.begin()), std::make_move_iterator(captured.end()));
    captured.clear();
    return result;
}

} // namespace ludashi::diagnostics
