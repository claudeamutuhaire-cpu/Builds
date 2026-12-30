cmake_minimum_required(VERSION 3.22.1)
project(whistle_jni LANGUAGES C CXX)

add_library(cactus STATIC IMPORTED)
set_target_properties(cactus PROPERTIES
    IMPORTED_LOCATION "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/armeabi-v7a/libcactus.a"
)

add_library(whistle_jni SHARED native-lib.cpp)

target_include_directories(whistle_jni PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/include"
)

find_library(log-lib log)
find_library(android-lib android)
find_library(dl-lib dl)
find_library(m-lib m)

target_link_libraries(whistle_jni PRIVATE
    cactus
    ${log-lib}
    ${android-lib}
    ${dl-lib}
    ${m-lib}
    c++_shared
)
