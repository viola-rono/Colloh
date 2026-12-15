cmake_minimum_required(VERSION 3.20)
project(telefam_android_ndk LANGUAGES CXX)

set(TELEFAM_BUILD_JNI ON CACHE BOOL "" FORCE)
set(TELEFAM_BUILD_TESTS OFF CACHE BOOL "" FORCE)

add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../core ${CMAKE_CURRENT_BINARY_DIR}/core)
