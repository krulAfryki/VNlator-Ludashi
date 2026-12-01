#pragma once

#include <iterator>
#include <string>
#include <utility>
#include <vector>
#include <fmt/format.h>

namespace ludashi::diagnostics {

enum class Severity { Info, Warning, Error };

void Emit(Severity severity, const char* message);
// Keeps a bounded copy of emitted messages so the app can put them into its log file.
void SetCapture(bool enabled);
std::vector<std::string> TakeCaptured();

template <typename... Args>
void Write(Severity severity, fmt::format_string<Args...> format, Args&&... args) {
    fmt::memory_buffer message;
    fmt::format_to(std::back_inserter(message), format, std::forward<Args>(args)...);
    message.push_back('\0');
    Emit(severity, message.data());
}

} // namespace ludashi::diagnostics
