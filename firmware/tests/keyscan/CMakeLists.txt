# Bla T9 keypad scan: debouncing, legend, held and repeat timing, ghost rejection (M07b).
cmake_minimum_required(VERSION 3.20.0)
find_package(Zephyr REQUIRED HINTS $ENV{ZEPHYR_BASE})
project(ouver_keyscan_test)

set(FW ${CMAKE_CURRENT_SOURCE_DIR}/../..)
target_include_directories(app PRIVATE ${FW}/bla/src)
target_sources(app PRIVATE src/main.c ${FW}/bla/src/keyscan.c)
