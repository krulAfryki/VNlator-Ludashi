// A libvulkan.so for running the Android renderer on a PC with a software driver (lavapipe):
// the Android surface becomes a headless surface, the Android-only device extensions are
// dropped, and every presented image is copied out so a test can look at it.
#define VK_NO_PROTOTYPES
#include <vulkan/vulkan.h>
#include <algorithm>
#include <cstdio>
#include <cstring>
#include <dlfcn.h>
#include <map>
#include <mutex>
#include <string>
#include <vector>

namespace {
PFN_vkGetInstanceProcAddr realGipa;
PFN_vkGetDeviceProcAddr realGdpa;
VkInstance instance;
VkPhysicalDevice physical;
VkDevice device;
uint32_t family;
struct Swapchain { VkExtent2D extent; std::vector<VkImage> images; };
std::map<VkSwapchainKHR, Swapchain> swapchains;
std::mutex mutex;
std::vector<uint32_t> frame;
uint32_t frameWidth, frameHeight;

template <class T> T Instance(const char* name) { return reinterpret_cast<T>(realGipa(instance, name)); }
template <class T> T Device(const char* name) { return reinterpret_cast<T>(realGdpa(device, name)); }

void Load() {
    if (realGipa) return;
    void* library = dlopen("libvulkan.so.1", RTLD_NOW | RTLD_LOCAL);
    if (library) realGipa = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(library, "vkGetInstanceProcAddr"));
}

VkResult VKAPI_CALL CreateInstance(const VkInstanceCreateInfo* info, const VkAllocationCallbacks* a, VkInstance* out) {
    std::vector<const char*> names(info->ppEnabledExtensionNames,
                                   info->ppEnabledExtensionNames + info->enabledExtensionCount);
    for (auto& name : names)
        if (!std::strcmp(name, "VK_KHR_android_surface")) name = "VK_EXT_headless_surface";
    VkInstanceCreateInfo copy = *info;
    copy.ppEnabledExtensionNames = names.data();
    const VkResult result = reinterpret_cast<PFN_vkCreateInstance>(realGipa(nullptr, "vkCreateInstance"))(&copy, a, out);
    if (result == VK_SUCCESS) instance = *out;
    return result;
}
VkResult VKAPI_CALL CreateAndroidSurface(VkInstance i, const void*, const VkAllocationCallbacks* a, VkSurfaceKHR* out) {
    VkHeadlessSurfaceCreateInfoEXT info{VK_STRUCTURE_TYPE_HEADLESS_SURFACE_CREATE_INFO_EXT, nullptr, 0};
    return Instance<PFN_vkCreateHeadlessSurfaceEXT>("vkCreateHeadlessSurfaceEXT")(i, &info, a, out);
}
std::vector<VkExtensionProperties> Extensions(VkPhysicalDevice d) {
    const auto enumerate = Instance<PFN_vkEnumerateDeviceExtensionProperties>("vkEnumerateDeviceExtensionProperties");
    uint32_t count = 0;
    enumerate(d, nullptr, &count, nullptr);
    std::vector<VkExtensionProperties> list(count);
    enumerate(d, nullptr, &count, list.data());
    return list;
}
bool Has(const std::vector<VkExtensionProperties>& list, const char* name) {
    return std::any_of(list.begin(), list.end(), [&](const auto& e) { return !std::strcmp(e.extensionName, name); });
}
VkResult VKAPI_CALL EnumerateDeviceExtensions(VkPhysicalDevice d, const char*, uint32_t* count,
                                              VkExtensionProperties* out) {
    auto list = Extensions(d);
    if (!Has(list, "VK_EXT_queue_family_foreign"))
        list.push_back({"VK_EXT_queue_family_foreign", 1});
    if (out) std::copy_n(list.begin(), std::min<size_t>(*count, list.size()), out);
    *count = uint32_t(list.size());
    return VK_SUCCESS;
}
VkResult VKAPI_CALL CreateDevice(VkPhysicalDevice d, const VkDeviceCreateInfo* info,
                                 const VkAllocationCallbacks* a, VkDevice* out) {
    const auto available = Extensions(d);
    std::vector<const char*> names;
    for (uint32_t i = 0; i < info->enabledExtensionCount; ++i)
        if (Has(available, info->ppEnabledExtensionNames[i])) names.push_back(info->ppEnabledExtensionNames[i]);
    VkDeviceCreateInfo copy = *info;
    copy.enabledExtensionCount = uint32_t(names.size());
    copy.ppEnabledExtensionNames = names.data();
    const VkResult result = Instance<PFN_vkCreateDevice>("vkCreateDevice")(d, &copy, a, out);
    if (result == VK_SUCCESS) {
        physical = d;
        device = *out;
        family = info->pQueueCreateInfos[0].queueFamilyIndex;
        realGdpa = Instance<PFN_vkGetDeviceProcAddr>("vkGetDeviceProcAddr");
    }
    return result;
}
VkResult VKAPI_CALL CreateSwapchain(VkDevice d, const VkSwapchainCreateInfoKHR* info,
                                    const VkAllocationCallbacks* a, VkSwapchainKHR* out) {
    VkSwapchainCreateInfoKHR copy = *info;
    copy.imageUsage |= VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
    const VkResult result = Device<PFN_vkCreateSwapchainKHR>("vkCreateSwapchainKHR")(d, &copy, a, out);
    if (result == VK_SUCCESS) {
        std::lock_guard lock(mutex);
        auto& chain = swapchains[*out];
        chain.extent = info->imageExtent;
        const auto get = Device<PFN_vkGetSwapchainImagesKHR>("vkGetSwapchainImagesKHR");
        uint32_t count = 0;
        get(d, *out, &count, nullptr);
        chain.images.resize(count);
        get(d, *out, &count, chain.images.data());
    }
    return result;
}
void Copy(VkQueue queue, VkImage image, VkExtent2D extent, uint32_t waits, const VkSemaphore* semaphores) {
    const VkDeviceSize size = VkDeviceSize(extent.width) * extent.height * 4;
    VkBufferCreateInfo bufferInfo{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
    bufferInfo.size = size;
    bufferInfo.usage = VK_BUFFER_USAGE_TRANSFER_DST_BIT;
    VkBuffer buffer;
    Device<PFN_vkCreateBuffer>("vkCreateBuffer")(device, &bufferInfo, nullptr, &buffer);
    VkMemoryRequirements need;
    Device<PFN_vkGetBufferMemoryRequirements>("vkGetBufferMemoryRequirements")(device, buffer, &need);
    VkPhysicalDeviceMemoryProperties properties;
    Instance<PFN_vkGetPhysicalDeviceMemoryProperties>("vkGetPhysicalDeviceMemoryProperties")(physical, &properties);
    VkMemoryAllocateInfo allocate{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
    allocate.allocationSize = need.size;
    constexpr VkMemoryPropertyFlags wanted = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
    for (uint32_t i = 0; i < properties.memoryTypeCount; ++i)
        if ((need.memoryTypeBits >> i & 1) && (properties.memoryTypes[i].propertyFlags & wanted) == wanted) {
            allocate.memoryTypeIndex = i;
            break;
        }
    VkDeviceMemory memory;
    Device<PFN_vkAllocateMemory>("vkAllocateMemory")(device, &allocate, nullptr, &memory);
    Device<PFN_vkBindBufferMemory>("vkBindBufferMemory")(device, buffer, memory, 0);
    VkCommandPoolCreateInfo poolInfo{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
    poolInfo.queueFamilyIndex = family;
    VkCommandPool pool;
    Device<PFN_vkCreateCommandPool>("vkCreateCommandPool")(device, &poolInfo, nullptr, &pool);
    VkCommandBufferAllocateInfo commandInfo{VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO};
    commandInfo.commandPool = pool;
    commandInfo.commandBufferCount = 1;
    VkCommandBuffer command;
    Device<PFN_vkAllocateCommandBuffers>("vkAllocateCommandBuffers")(device, &commandInfo, &command);
    VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    Device<PFN_vkBeginCommandBuffer>("vkBeginCommandBuffer")(command, &begin);
    const auto barrier = Device<PFN_vkCmdPipelineBarrier>("vkCmdPipelineBarrier");
    VkImageMemoryBarrier change{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
    change.oldLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
    change.newLayout = VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL;
    change.srcQueueFamilyIndex = change.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    change.image = image;
    change.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    change.srcAccessMask = VK_ACCESS_MEMORY_WRITE_BIT;
    change.dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
    barrier(command, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, nullptr, 0, nullptr, 1, &change);
    VkBufferImageCopy region{};
    region.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
    region.imageExtent = {extent.width, extent.height, 1};
    Device<PFN_vkCmdCopyImageToBuffer>("vkCmdCopyImageToBuffer")(command, image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                                                                 buffer, 1, &region);
    std::swap(change.oldLayout, change.newLayout);
    change.srcAccessMask = VK_ACCESS_TRANSFER_READ_BIT;
    change.dstAccessMask = 0;
    barrier(command, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, 0, 0, nullptr, 0, nullptr, 1, &change);
    Device<PFN_vkEndCommandBuffer>("vkEndCommandBuffer")(command);
    std::vector<VkPipelineStageFlags> stages(waits, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT);
    VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};
    submit.waitSemaphoreCount = waits;
    submit.pWaitSemaphores = semaphores;
    submit.pWaitDstStageMask = stages.data();
    submit.commandBufferCount = 1;
    submit.pCommandBuffers = &command;
    Device<PFN_vkQueueSubmit>("vkQueueSubmit")(queue, 1, &submit, VK_NULL_HANDLE);
    Device<PFN_vkQueueWaitIdle>("vkQueueWaitIdle")(queue);
    void* mapped;
    Device<PFN_vkMapMemory>("vkMapMemory")(device, memory, 0, size, 0, &mapped);
    {
        std::lock_guard lock(mutex);
        frameWidth = extent.width;
        frameHeight = extent.height;
        frame.resize(size_t(extent.width) * extent.height);
        const auto* bytes = static_cast<const uint8_t*>(mapped);
        for (size_t i = 0; i < frame.size(); ++i)  // RGBA8 image to 0xAARRGGBB
            frame[i] = 0xff000000u | uint32_t(bytes[i * 4]) << 16 | uint32_t(bytes[i * 4 + 1]) << 8 | bytes[i * 4 + 2];
    }
    Device<PFN_vkDestroyCommandPool>("vkDestroyCommandPool")(device, pool, nullptr);
    Device<PFN_vkDestroyBuffer>("vkDestroyBuffer")(device, buffer, nullptr);
    Device<PFN_vkFreeMemory>("vkFreeMemory")(device, memory, nullptr);
}
VkResult VKAPI_CALL QueuePresent(VkQueue queue, const VkPresentInfoKHR* info) {
    Swapchain chain;
    {
        std::lock_guard lock(mutex);
        chain = swapchains[info->pSwapchains[0]];
    }
    Copy(queue, chain.images[info->pImageIndices[0]], chain.extent, info->waitSemaphoreCount, info->pWaitSemaphores);
    VkPresentInfoKHR copy = *info;
    copy.waitSemaphoreCount = 0;  // the copy waited for them
    return Device<PFN_vkQueuePresentKHR>("vkQueuePresentKHR")(queue, &copy);
}
PFN_vkVoidFunction Wrapped(const char* name);
PFN_vkVoidFunction VKAPI_CALL GetDeviceProc(VkDevice d, const char* name) {
    if (const auto own = Wrapped(name)) return own;
    return realGdpa(d, name);
}
PFN_vkVoidFunction Wrapped(const char* name) {
    const std::string n = name;
#define WRAP(function, own) if (n == function) return reinterpret_cast<PFN_vkVoidFunction>(own)
    WRAP("vkCreateInstance", CreateInstance);
    WRAP("vkCreateAndroidSurfaceKHR", CreateAndroidSurface);
    WRAP("vkEnumerateDeviceExtensionProperties", EnumerateDeviceExtensions);
    WRAP("vkCreateDevice", CreateDevice);
    WRAP("vkGetDeviceProcAddr", GetDeviceProc);
    WRAP("vkCreateSwapchainKHR", CreateSwapchain);
    WRAP("vkQueuePresentKHR", QueuePresent);
#undef WRAP
    return nullptr;
}
} // namespace

extern "C" __attribute__((visibility("default"))) PFN_vkVoidFunction VKAPI_CALL
vkGetInstanceProcAddr(VkInstance i, const char* name) {
    Load();
    if (!realGipa) return nullptr;
    if (const auto own = Wrapped(name)) return own;
    return realGipa(i, name);
}
// The last presented image as 0xAARRGGBB; returns false before the first one.
extern "C" __attribute__((visibility("default"))) bool shim_read_frame(std::vector<uint32_t>& out,
                                                                       int& width, int& height) {
    std::lock_guard lock(mutex);
    if (frame.empty()) return false;
    out = frame;
    width = int(frameWidth);
    height = int(frameHeight);
    return true;
}
