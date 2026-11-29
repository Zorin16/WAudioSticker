cmake_minimum_required(VERSION 3.22.1)
project("stiksound_node_jni")

add_library(native-lib SHARED native-lib.cpp)

add_library(libnode SHARED IMPORTED)
set_target_properties(libnode PROPERTIES IMPORTED_LOCATION
    ${CMAKE_SOURCE_DIR}/../../../libnode/bin/${ANDROID_ABI}/libnode.so)

target_include_directories(native-lib PRIVATE
    ${CMAKE_SOURCE_DIR}/../../../libnode/include/node)

find_library(log-lib log)

target_link_libraries(native-lib libnode ${log-lib})

# Motor v2 (Simple-Sticker): libwebp nativo C++ WebPAnimEncoder
if(EXISTS "${CMAKE_SOURCE_DIR}/libwebp/CMakeLists.txt")
    set(WEBP_BUILD_ANIM_UTILS OFF CACHE BOOL "" FORCE)
    set(WEBP_BUILD_CWEBP OFF CACHE BOOL "" FORCE)
    set(WEBP_BUILD_DWEBP OFF CACHE BOOL "" FORCE)
    set(WEBP_BUILD_GIF2WEBP OFF CACHE BOOL "" FORCE)
    set(WEBP_BUILD_IMG2WEBP OFF CACHE BOOL "" FORCE)
    set(WEBP_BUILD_VWEBP OFF CACHE BOOL "" FORCE)
    set(WEBP_BUILD_WEBPINFO OFF CACHE BOOL "" FORCE)
    set(WEBP_BUILD_WEBPMUX OFF CACHE BOOL "" FORCE)
    set(WEBP_BUILD_EXTRAS OFF CACHE BOOL "" FORCE)
    set(WEBP_BUILD_LIBWEBPMUX ON CACHE BOOL "" FORCE)
    set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

    add_subdirectory(libwebp EXCLUDE_FROM_ALL)
    add_library(webp_anim_jni SHARED webp_anim_jni.cpp)
    target_include_directories(webp_anim_jni PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/libwebp/src)
    target_link_libraries(webp_anim_jni PRIVATE webp libwebpmux ${log-lib})
    target_link_options(webp_anim_jni PRIVATE -Wl,-z,max-page-size=16384)
endif()
