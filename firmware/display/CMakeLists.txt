# Ouver display firmware (M05): Zephyr app for the Seeed XIAO nRF52840 Sense.
#   west build -b xiao_ble/nrf52840/sense firmware/display
cmake_minimum_required(VERSION 3.20.0)
find_package(Zephyr REQUIRED HINTS $ENV{ZEPHYR_BASE})
project(ouver_display)

# Battery and bond button are shared with the Bla keyboards (M07b); the link order is unchanged.
set(COMMON ${CMAKE_CURRENT_SOURCE_DIR}/../common)
target_include_directories(app PRIVATE src ${COMMON}/protocol ${COMMON}/audio ${COMMON}/power ${COMMON}/input)
target_sources(app PRIVATE
  src/main.c
  src/ble.c
  src/oled.c
  src/mic.c
  ${COMMON}/power/battery.c
  ${COMMON}/power/battery_level.c
  ${COMMON}/input/button.c
  src/controller.c
  src/screen.c
  src/font_6x12.c
  ${COMMON}/protocol/ouver_protocol.c
  ${COMMON}/audio/loudness.c
  ${COMMON}/audio/ima_adpcm.c
  ${COMMON}/audio/audio_stream.c
)
