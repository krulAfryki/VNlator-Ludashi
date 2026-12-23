#pragma once

#include <array>
#include <cstdint>
#include <utility>
#include <vector>

namespace ludashi::x11 {

class DisplayRuntime;
class WindowTree;

class KeyState final {
public:
    explicit KeyState(DisplayRuntime& display);
    static constexpr uint32_t GetKeycodeMin() { return 8; }
    static constexpr uint32_t GetKeycodeMax() { return 255; }
    static constexpr uint32_t GetKeysymsPerKeycode() { return 2; }
    static constexpr uint32_t GetKeycodesCount() { return 248; }

    const std::array<uint32_t, 496>& GetKeysyms() const;
    std::array<uint8_t, 32> GetKeymap() const;
    uint32_t GetModifiersMask() const { return modifiers; }
    void SetKeyState(uint32_t code, bool down);
    // Press/release by keysym (text input). A keysym no key types unshifted is bound to a
    // spare keycode first (MappingNotify to all clients), in both columns, so modifiers
    // do not change it. Release goes to the keycode the press used.
    void InjectKeysym(uint32_t keysym, bool down);

private:
    friend class WindowTree;
    void ApplyKeyState(uint32_t code, bool down);
    DisplayRuntime& display;
    std::array<uint32_t, 496> keysyms;
    std::vector<std::pair<uint32_t, uint8_t>> injected; // Held: keysym, keycode.
    static constexpr uint32_t kSpareKeys = 10; // Spare keycodes bound for text input.
    uint32_t nextSpare{};
    std::array<uint64_t, 4> physicalPressed{};
    std::array<uint64_t, 4> pressed{};
    uint32_t modifiers{};
};

} // namespace ludashi::x11
