set(X11 ${CMAKE_CURRENT_SOURCE_DIR}/../..)
set(VULKAN_RENDERER_DIR ${X11}/../winlator/renderer/vulkan)

set(shaders)
foreach(pair vert:window.vert frag:window.frag sgsr_frag:window_sgsr.frag fsr1_frag:window_fsr1.frag
        lanczos_frag:window_lanczos.frag stretch_frag:window_stretch.frag postfx_frag:window_postfx.frag)
    string(REPLACE ":" ";" pair ${pair})
    list(GET pair 0 name)
    list(GET pair 1 source)
    set(header ${CMAKE_CURRENT_BINARY_DIR}/window_${name}.h)
    add_custom_command(OUTPUT ${header}
        COMMAND glslangValidator -V --vn window_${name}_code -x -o ${header} ${VULKAN_RENDERER_DIR}/${source}
        DEPENDS ${VULKAN_RENDERER_DIR}/${source})
    list(APPEND shaders ${header})
endforeach()

# The app build does not compile VulkanRendererContext.cpp as it is: the CMakeLists one level up
# edits a copy. Run the same edits, so this tests what the app runs.
file(READ ${X11}/../CMakeLists.txt app)
string(FIND "${app}" "set(VULKAN_CONTEXT_SOURCE " first)
string(FIND "${app}" "file(WRITE \${VULKAN_CONTEXT_LEGACY}" last)
if(first EQUAL -1 OR last EQUAL -1)
    message(FATAL_ERROR "cannot find the VulkanRendererContext edits in the app's CMakeLists.txt")
endif()
math(EXPR length "${last} - ${first}")
string(SUBSTRING "${app}" ${first} ${length} edits)
set(VULKAN_CONTEXT_LEGACY ${CMAKE_CURRENT_BINARY_DIR}/VulkanRendererContext_legacy.cpp)
file(WRITE ${CMAKE_CURRENT_BINARY_DIR}/edits.cmake
    "${edits}file(WRITE ${VULKAN_CONTEXT_LEGACY} \"\${VULKAN_CONTEXT_TEXT}\")\n")
include(${CMAKE_CURRENT_BINARY_DIR}/edits.cmake)

add_library(vulkan_shim SHARED shim.cpp)
set_target_properties(vulkan_shim PROPERTIES OUTPUT_NAME vulkan NO_SONAME OFF)
target_compile_features(vulkan_shim PRIVATE cxx_std_20)
target_link_libraries(vulkan_shim PRIVATE ${CMAKE_DL_LIBS})

file(GLOB sources ${X11}/core/*.cpp ${X11}/core/io/*.cpp ${X11}/core/cursor/*.cpp ${X11}/base/*.cpp)
foreach(source IN LISTS NATIVE_SOURCES)
    list(APPEND sources ${X11}/${source})
endforeach()
add_executable(ludashix11_vk_host ${sources} support.cpp
    ${VULKAN_CONTEXT_LEGACY}
    ${VULKAN_RENDERER_DIR}/VulkanRendererFilters.cpp
    ${VULKAN_RENDERER_DIR}/VulkanRendererPipelineOpt.cpp
    ${VULKAN_RENDERER_DIR}/VulkanRendererWfg.cpp
    ${VULKAN_RENDERER_DIR}/vk_dispatch.c
    ${VULKAN_RENDERER_DIR}/view_transformation.cpp
    ${VULKAN_RENDERER_DIR}/xform.cpp
    ${X11}/src/native_renderer.cpp ${X11}/tests/host_backend.cpp ${shaders})
set_source_files_properties(${X11}/src/native_renderer.cpp PROPERTIES
    COMPILE_DEFINITIONS CreateNativeRenderer=CreateVulkanRenderer)
target_include_directories(ludashix11_vk_host PRIVATE include ${X11}/tests/stubs ${X11} ${X11}/include
    ${X11}/third_party ${VULKAN_RENDERER_DIR} ${CMAKE_CURRENT_BINARY_DIR})
target_compile_features(ludashix11_vk_host PRIVATE cxx_std_20)
target_compile_definitions(ludashix11_vk_host PRIVATE LUDASHI_HOST_TEST=1 LUDASHI_VULKAN_HOST=1
    LUDASHI_NATIVE_X11=1 VK_USE_PLATFORM_ANDROID_KHR FMT_HEADER_ONLY=1)
target_compile_options(ludashix11_vk_host PRIVATE "$<$<COMPILE_LANGUAGE:CXX>:-include;${X11}/include/common.h>")
target_link_libraries(ludashix11_vk_host PRIVATE pthread ${CMAKE_DL_LIBS})
add_dependencies(ludashix11_vk_host vulkan_shim)
