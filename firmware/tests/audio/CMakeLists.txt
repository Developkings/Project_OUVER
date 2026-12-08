# Audio stream tests (M06): the shared IMA ADPCM vectors (tests/adpcm/vectors.tsv) and the board's
# stream (pre-roll, bursts, sequence numbers) on a real recording.
cmake_minimum_required(VERSION 3.20.0)
find_package(Zephyr REQUIRED HINTS $ENV{ZEPHYR_BASE})
project(ouver_audio_test)

set(FW ${CMAKE_CURRENT_SOURCE_DIR}/../..)
target_include_directories(app PRIVATE ${FW}/common/audio ${FW}/common/protocol)
target_sources(app PRIVATE src/main.c ${FW}/common/audio/ima_adpcm.c ${FW}/common/audio/audio_stream.c
  ${FW}/common/audio/loudness.c)

# The vectors file is read as it is, so the firmware checks the very lines the app checks.
set(gen_dir ${ZEPHYR_BINARY_DIR}/include/generated)
generate_inc_file_for_target(app ${FW}/../tests/adpcm/vectors.tsv ${gen_dir}/adpcm_vectors.tsv.inc)
# Vosk's demo recording (Apache-2.0, see THIRD_PARTY.md): a man reading, 16 kHz mono 16-bit.
generate_inc_file_for_target(app ${FW}/../tests/fixtures/audio/10001-90210-01803.wav ${gen_dir}/speech.wav.inc)
