# The display's message handling with fake hardware: refusals, timers, modes, write security, battery.
cmake_minimum_required(VERSION 3.20.0)
find_package(Zephyr REQUIRED HINTS $ENV{ZEPHYR_BASE})
project(ouver_controller_test)

set(FW ${CMAKE_CURRENT_SOURCE_DIR}/../..)
target_include_directories(app PRIVATE ${FW}/common/protocol ${FW}/common/audio ${FW}/common/power
  ${FW}/display/src)
target_sources(app PRIVATE src/main.c ${FW}/common/protocol/ouver_protocol.c
  ${FW}/display/src/controller.c ${FW}/display/src/screen.c ${FW}/display/src/font_6x12.c
  ${FW}/common/power/battery_level.c)
