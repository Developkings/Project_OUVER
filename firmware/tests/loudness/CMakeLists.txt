# Speech detector tests on a real recording and on planted steady noises.
cmake_minimum_required(VERSION 3.20.0)
find_package(Zephyr REQUIRED HINTS $ENV{ZEPHYR_BASE})
project(ouver_loudness_test)

set(FW ${CMAKE_CURRENT_SOURCE_DIR}/../..)
target_include_directories(app PRIVATE ${FW}/common/audio)
target_sources(app PRIVATE src/main.c ${FW}/common/audio/loudness.c)

# Vosk's demo recording (Apache-2.0, see THIRD_PARTY.md): a man reading, 16 kHz mono 16-bit.
set(gen_dir ${ZEPHYR_BINARY_DIR}/include/generated)
generate_inc_file_for_target(app ${FW}/../tests/fixtures/audio/10001-90210-01803.wav ${gen_dir}/speech.wav.inc)
