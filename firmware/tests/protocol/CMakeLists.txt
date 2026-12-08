# Protocol tests: the shared vectors (tests/protocol/vectors.tsv) and failure paths.
cmake_minimum_required(VERSION 3.20.0)
find_package(Zephyr REQUIRED HINTS $ENV{ZEPHYR_BASE})
project(ouver_protocol_test)

set(COMMON ${CMAKE_CURRENT_SOURCE_DIR}/../../common)
target_include_directories(app PRIVATE ${COMMON}/protocol)
target_sources(app PRIVATE src/main.c ${COMMON}/protocol/ouver_protocol.c)

# The vectors file is read as it is, so the firmware checks the very lines the app checks.
set(gen_dir ${ZEPHYR_BINARY_DIR}/include/generated)
generate_inc_file_for_target(app ${CMAKE_CURRENT_SOURCE_DIR}/../../../tests/protocol/vectors.tsv
  ${gen_dir}/vectors.tsv.inc)
