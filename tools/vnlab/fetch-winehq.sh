#!/usr/bin/env bash
# Downloads wine-devel, wine-devel-amd64 and wine-devel-i386 <version> (e.g. 11.9~noble-1) from
# dl.winehq.org into <dir>, verifying the signed InRelease, Packages.gz and .deb SHA-256 sums.
set -euo pipefail
ver="$1"; dir="$2"; base=https://dl.winehq.org/wine-builds/ubuntu
mkdir -p "$dir"; cd "$dir"
curl -fsSL https://dl.winehq.org/wine-builds/winehq.key -o winehq.key
gpg --batch --yes --dearmor -o winehq.gpg winehq.key
curl -fsSL "$base/dists/noble/InRelease" -o InRelease
gpgv --keyring ./winehq.gpg InRelease 2> gpgv.log || { cat gpgv.log; echo "InRelease signature check failed" >&2; exit 1; }
for arch in amd64 i386; do
    curl -fsSL "$base/dists/noble/main/binary-$arch/Packages.gz" -o "Packages-$arch.gz"
    want=$(awk '/^SHA256:/{f=1;next} /^[A-Z]/{f=0} f && $3=="main/binary-'$arch'/Packages.gz"{print $1}' InRelease)
    echo "$want  Packages-$arch.gz" | sha256sum -c --quiet
done
get() { # package arch
    local rec fn sum
    rec=$(zcat "Packages-$2.gz" | awk -v p="$1" -v v="$ver" 'BEGIN{RS=""} $0 ~ "\nVersion: " v "\n" && $0 ~ "^Package: " p "\n"')
    fn=$(sed -n 's/^Filename: //p' <<< "$rec"); sum=$(sed -n 's/^SHA256: //p' <<< "$rec")
    [ -n "$fn" ] || { echo "$1 $ver ($2) not in the WineHQ repo" >&2; exit 1; }
    [ -f "$(basename "$fn")" ] && echo "$sum  $(basename "$fn")" | sha256sum -c --quiet 2>/dev/null && return
    curl -fsSL "$base/$fn" -o "$(basename "$fn")"
    echo "$sum  $(basename "$fn")" | sha256sum -c --quiet
    echo "downloaded $(basename "$fn")"
}
get wine-devel amd64; get wine-devel-amd64 amd64; get wine-devel-i386 i386
