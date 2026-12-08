# Bla keyboard controller with fake hardware: KEY packets against the shared vectors, passkey
# entry, keyboard power, refusals, INFO and write security (M07b).
cmake_minimum_required(VERSION 3.20.0)
find_package(Zephyr REQUIRED HINTS $ENV{ZEPHYR_BASE})
project(ouver_bla_test)

set(FW ${CMAKE_CURRENT_SOURCE_DIR}/../..)
target_include_directories(app PRIVATE ${FW}/common/protocol ${FW}/bla/src)
target_sources(app PRIVATE src/main.c ${FW}/common/protocol/ouver_protocol.c ${FW}/bla/src/controller.c)

# The same vectors file the app and the protocol suite read.
set(gen_dir ${ZEPHYR_BINARY_DIR}/include/generated)
generate_inc_file_for_target(app ${FW}/../tests/protocol/vectors.tsv ${gen_dir}/vectors.tsv.inc)
