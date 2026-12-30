// Frame generation is not part of the host test: the renderer's calls into it do nothing.
#include "lsfg/vkr_lsfg.h"
#include "wfg/vkr_wfg.h"

VkrLsfg* vkr_lsfg_create(VkDevice device, VkPhysicalDevice physical_device, const char* cache_path, bool allow_fp16) { return {}; }
void vkr_lsfg_destroy(VkrLsfg* lsfg) {}
void vkr_lsfg_configure(VkrLsfg* lsfg, uint32_t multiplier, uint32_t target_rate, float flow_scale, float refresh_rate) {}
void vkr_lsfg_set_refresh_rate(VkrLsfg* lsfg, float refresh_rate) {}
void vkr_lsfg_set_guest_extent(VkrLsfg* lsfg, uint32_t width, uint32_t height) {}
bool vkr_lsfg_needs_rebuild(const VkrLsfg* lsfg, uint32_t width, uint32_t height, VkFormat format) { return {}; }
bool vkr_lsfg_prepare(VkrLsfg* lsfg, uint32_t width, uint32_t height, VkFormat format) { return {}; }
uint32_t vkr_lsfg_plan(VkrLsfg* lsfg, uint32_t capacity, uint64_t source_frames) { return {}; }
void vkr_lsfg_process(VkrLsfg* lsfg, VkCommandBuffer cmd, VkImage source, uint32_t width, uint32_t height, uint32_t generations) {}
void vkr_lsfg_generate_into(VkrLsfg* lsfg, VkCommandBuffer cmd, uint32_t generation, uint32_t target_index, VkImage target_image, VkImageView target_view, uint32_t width, uint32_t height) {}
void vkr_lsfg_forget_targets(VkrLsfg* lsfg) {}
void vkr_lsfg_reset(VkrLsfg* lsfg) {}
bool vkr_wfg_bind_dispatch(PFN_vkGetInstanceProcAddr gipa, VkInstance instance) { return {}; }
VkrWfg* vkr_wfg_create(VkDevice device, VkPhysicalDevice physicalDevice) { return {}; }
void vkr_wfg_destroy(VkrWfg* engine) {}
void vkr_wfg_configure(VkrWfg* engine, uint32_t multiplier, uint32_t targetRate, uint32_t quality, float refreshRate) {}
bool vkr_wfg_prepare(VkrWfg* engine, uint32_t width, uint32_t height, VkFormat format) { return {}; }
uint32_t vkr_wfg_plan(VkrWfg* engine, uint32_t capacity, uint64_t sourceFrames, float refreshRate) { return {}; }
bool vkr_wfg_needs_history(const VkrWfg* engine) { return {}; }
void vkr_wfg_process(VkrWfg* engine, VkCommandBuffer cmd, VkImage source, uint32_t width, uint32_t height, uint32_t generations) {}
void vkr_wfg_generate_into(VkrWfg* engine, VkCommandBuffer cmd, uint32_t generation, VkImage target, VkImageView view, uint32_t width, uint32_t height) {}
void vkr_wfg_forget_targets(VkrWfg* engine) {}
