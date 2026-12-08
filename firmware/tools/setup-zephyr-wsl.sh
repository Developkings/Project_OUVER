#!/usr/bin/env bash
# Installs the Zephyr build and test tools inside the WSL distro Ubuntu-24.04 (approved 2026-12-06).
# Run once, as root:   wsl -d Ubuntu-24.04 -u root -- bash firmware/tools/setup-zephyr-wsl.sh
# Result: workspace /opt/zephyr-ws (Zephyr v4.5.0 with only the modules this firmware needs),
# Python venv /opt/zephyr-ws/.venv with west and twister, Zephyr SDK 1.0.1 with the ARM toolchain
# only under /opt. native_sim builds with the host gcc (multilib for the 32-bit default target).
set -euo pipefail
ZEPHYR_TAG=v4.5.0
SDK_VERSION=1.0.1
WS=/opt/zephyr-ws

export DEBIAN_FRONTEND=noninteractive
apt-get update -q
apt-get install -y -q --no-install-recommends git cmake ninja-build gperf ccache dfu-util \
  device-tree-compiler wget curl python3-dev python3-venv python3-pip xz-utils file make \
  gcc gcc-multilib g++-multilib libmagic1 ca-certificates

mkdir -p "$WS"
[ -d "$WS/.venv" ] || python3 -m venv "$WS/.venv"
. "$WS/.venv/bin/activate"
pip install -q west

if [ ! -d "$WS/.west" ]; then
  west init -m https://github.com/zephyrproject-rtos/zephyr --mr "$ZEPHYR_TAG" "$WS"
fi
cd "$WS"
# Only the modules the nRF52840 build needs; everything else stays out (size). The Bluetooth host's
# pairing (LE Secure Connections) needs the PSA crypto API: mbedtls and tf-psa-crypto, Apache-2.0.
west config manifest.project-filter -- '-.*,+cmsis,+cmsis_6,+hal_nordic,+mbedtls,+tf-psa-crypto,+tf-psa-crypto-drivers'
west update --narrow -o=--depth=1
pip install -q -r zephyr/scripts/requirements-base.txt \
  -r zephyr/scripts/requirements-build-test.txt -r zephyr/scripts/requirements-run-test.txt
west zephyr-export

if [ ! -d "/opt/zephyr-sdk-$SDK_VERSION" ]; then
  west sdk install --version "$SDK_VERSION" --install-base /opt -t arm-zephyr-eabi
fi
echo "OK Zephyr $ZEPHYR_TAG, SDK $SDK_VERSION"
