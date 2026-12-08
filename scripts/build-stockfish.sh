#!/usr/bin/env bash
set -euo pipefail
ndk="$(realpath "$1")"
out="$(realpath -m "$2")"
tools="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
test -x "$tools/llvm-strip"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
cd "$work"

fetch() {
    local url="$1" file="$2" sha="$3"
    curl --fail --silent --show-error --location --retry 3 "$url" -o "$file"
    printf '%s  %s\n' "$sha" "$file" | sha256sum --check
}

fetch https://codeload.github.com/official-stockfish/Stockfish/tar.gz/refs/tags/sf_17.1 \
    stockfish-17.1.tar.gz 0cfd9396438798cc68f5c0d5fa0bb458bb8ffff7de06add841aaeace86bec1f1
tar -xf stockfish-17.1.tar.gz
cd Stockfish-sf_17.1/src
networks=https://raw.githubusercontent.com/official-stockfish/networks/master
fetch "$networks/nn-1c0000000000.nnue" nn-1c0000000000.nnue \
    1c0000000000a67d629999d932d0c373f7450ce43cd12d0562868f4eaf9ae2ad
fetch "$networks/nn-37f18f62d772.nnue" nn-37f18f62d772.nnue \
    37f18f62d772f3107e1d6aaca3898c130c3c86f2ab63e6555fbbca20635a899d

export PATH="$tools:$PATH"
for abi in arm64-v8a x86_64; do
    case "$abi" in
        arm64-v8a) arch=armv8 ;;
        x86_64) arch=x86-64 ;;
    esac
    make clean >/dev/null
    # Prevent the upstream downloader from making any requests. Both networks
    # were already downloaded over verified HTTPS and checked above.
    make -o net -j"${STOCKFISH_JOBS:-4}" build ARCH="$arch" COMP=ndk \
        EXTRACXXFLAGS=-DNNUE_EMBEDDING_OFF EXTRALDFLAGS=-Wl,-z,max-page-size=16384
    make strip ARCH="$arch" COMP=ndk
    install -Dm755 stockfish "$out/jniLibs/$abi/libstockfish.so"
done
install -Dm644 ../../stockfish-17.1.tar.gz "$out/assets/stockfish/stockfish-17.1.tar.gz"
install -m644 ./*.nnue ../Copying.txt "$out/assets/stockfish/"
