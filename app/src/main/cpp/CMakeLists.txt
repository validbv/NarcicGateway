cmake_minimum_required(VERSION 3.22.1)
project(narcic_vault LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

if(NOT DEFINED VAULT_GEN_DIR OR "${VAULT_GEN_DIR}" STREQUAL "")
    set(VAULT_GEN_DIR "${CMAKE_CURRENT_BINARY_DIR}")
endif()

add_library(narcic_vault SHARED
    narcic_vault.cpp
    vault_crypto.cpp
)

find_library(LOG_LIB log)
target_link_libraries(narcic_vault PRIVATE ${LOG_LIB})

target_include_directories(narcic_vault PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${VAULT_GEN_DIR}"
)

target_compile_options(narcic_vault PRIVATE
    -Wall
    -Wextra
    -fvisibility=hidden
    -fvisibility-inlines-hidden
    -ffunction-sections
    -fdata-sections
    -fno-exceptions
    -fno-rtti
    $<$<NOT:$<CONFIG:Debug>>:-O2>
    $<$<NOT:$<CONFIG:Debug>>:-DNDEBUG>
)

target_link_options(narcic_vault PRIVATE
    -Wl,-z,max-page-size=16384
    -Wl,--gc-sections
    -Wl,--exclude-libs,ALL
    $<$<NOT:$<CONFIG:Debug>>:-Wl,-s>
)
