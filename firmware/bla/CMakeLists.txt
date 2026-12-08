# Ouver Bla keyboard firmware (M07b): Zephyr app for the plain Seeed XIAO nRF52840 (not the Sense).
#   west build -b xiao_ble firmware/bla                          4x4 keypad (Bla T9, the default)
#   west build -b xiao_ble firmware/bla -- -DBLA_KEYBOARD=cardkb  M5Stack CardKB (Bla CardKB)
cmake_minimum_required(VERSION 3.20.0)

set(BLA_KEYBOARD keypad CACHE STRING "Keyboard to build for: keypad or cardkb")
set_property(CACHE BLA_KEYBOARD PROPERTY STRINGS keypad cardkb)
if(NOT BLA_KEYBOARD MATCHES "^(keypad|cardkb)$")
  message(FATAL_ERROR "BLA_KEYBOARD must be keypad or cardkb, not '${BLA_KEYBOARD}'")
endif()
# Pins and settings of the chosen keyboard, on top of prj.conf and boards/xiao_ble.overlay.
list(APPEND EXTRA_CONF_FILE ${CMAKE_CURRENT_SOURCE_DIR}/${BLA_KEYBOARD}.conf)
list(APPEND EXTRA_DTC_OVERLAY_FILE ${CMAKE_CURRENT_SOURCE_DIR}/${BLA_KEYBOARD}.overlay)

find_package(Zephyr REQUIRED HINTS $ENV{ZEPHYR_BASE})
project(ouver_bla)

set(COMMON ${CMAKE_CURRENT_SOURCE_DIR}/../common)
target_include_directories(app PRIVATE src ${COMMON}/protocol ${COMMON}/power ${COMMON}/input)
target_sources(app PRIVATE
  src/main.c
  src/ble.c
  src/controller.c
  src/led.c
  ${COMMON}/protocol/ouver_protocol.c
  ${COMMON}/power/battery.c
  ${COMMON}/power/battery_level.c
  ${COMMON}/input/button.c
)
target_sources_ifdef(CONFIG_BLA_KEYPAD app PRIVATE src/matrix.c src/keyscan.c)
target_sources_ifdef(CONFIG_BLA_CARDKB app PRIVATE src/cardkb.c src/cardkb_poll.c)
