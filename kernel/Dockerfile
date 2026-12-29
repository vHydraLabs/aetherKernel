# Pinned build environment for Aether Kernel 27.0 (SM-G780G).
#   docker build -t aether-kernel-build kernel/
#   docker run --rm -v "$PWD":/aether -w /aether/kernel aether-kernel-build ./build.sh all
# clang-14 + GNU binutils: stock target. LLVM 20: un1ca/los23/los24 targets.
# Pin a digest (docker pull ubuntu:24.04 && docker inspect) for bit-exact rebuilds.
FROM ubuntu:24.04
ENV DEBIAN_FRONTEND=noninteractive LC_ALL=C.UTF-8
RUN apt-get update && apt-get install -y --no-install-recommends \
      clang-14 lld-14 llvm-14 clang-20 lld-20 llvm-20 binutils-aarch64-linux-gnu gcc-aarch64-linux-gnu \
      make bc bison flex cpio kmod libssl-dev libelf-dev device-tree-compiler \
      python3 python-is-python3 git zip xz-utils ca-certificates file \
    && rm -rf /var/lib/apt/lists/*
