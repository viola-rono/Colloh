cmake_minimum_required(VERSION 3.20)
project(telefam_core VERSION 1.0.0 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

option(TELEFAM_BUILD_JNI "Build Android JNI bindings" OFF)
option(TELEFAM_BUILD_TESTS "Build C++ core unit tests" ON)

add_library(telefam_core STATIC
    src/telefam_core.cpp
)

target_include_directories(telefam_core PUBLIC
    ${CMAKE_CURRENT_SOURCE_DIR}/include
)

if (MSVC)
    target_compile_options(telefam_core PRIVATE /W4 /WX)
else()
    target_compile_options(telefam_core PRIVATE -Wall -Wextra -Werror -fvisibility=hidden)
endif()

if (TELEFAM_BUILD_JNI)
    add_library(telefam_core_jni SHARED
        src/telefam_core.cpp
        src/jni_bridge.cpp
    )
    target_include_directories(telefam_core_jni PUBLIC
        ${CMAKE_CURRENT_SOURCE_DIR}/include
    )
    find_library(log-lib log)
    if (log-lib)
        target_link_libraries(telefam_core_jni ${log-lib})
    endif()
endif()

if (TELEFAM_BUILD_TESTS)
    enable_testing()
    add_executable(telefam_core_test tests/telefam_core_test.cpp)
    target_link_libraries(telefam_core_test PRIVATE telefam_core)
    add_test(NAME telefam_core_unit_tests COMMAND telefam_core_test)
endif()
