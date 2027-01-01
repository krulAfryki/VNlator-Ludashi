#!/usr/bin/env bash
# Puts the Android images the unit tests run on (one per "sdk" in app/src/test; 35 is the default) into ~/.m2.
# Maven Central limits downloads of these files per address (429) and asks builds to cache them: the workflows keep
# the folder between builds, and what is missing comes from Google's mirror of Maven Central. Checksums are pinned.
set -euo pipefail
artifact=android-all-instrumented
root="$HOME/.m2/repository/org/robolectric/$artifact"
base="https://maven-central.storage-download.googleapis.com/maven2/org/robolectric/$artifact"
while read -r sha version ext; do
  file="$root/$version/$artifact-$version.$ext"
  mkdir -p "$root/$version"
  if ! printf '%s  %s\n' "$sha" "$file" | sha512sum --check --status 2>/dev/null; then
    curl --fail --silent --show-error --location --retry 6 --retry-max-time 600 --connect-timeout 20 \
      "$base/$version/$artifact-$version.$ext" -o "$file.tmp"
    printf '%s  %s\n' "$sha" "$file.tmp" | sha512sum --check --status || { echo "wrong checksum: $file" >&2; exit 1; }
    mv "$file.tmp" "$file"
  fi
  printf '%s' "$sha" > "$file.sha512"
  echo "ok $version $ext"
done <<'FILES'
0c0048dd6cb9dc1fc81038ae9ef77383c842941e17ca5e961d0f9d3f0dda91c2ce31ca8ca11634e613927dbcc75259e39ed5e39ad5406a0ed4316576e0dc7a77 9-robolectric-4913185-2-i7 pom
24687b9ea919eb20f5e27e47274f2aa711e98eb332d4769d34044a3b4952a71393831d0a3f61ba726dc8fe220673a76138c11a0716f304999e5b029146fe88eb 9-robolectric-4913185-2-i7 jar
6593aa91a6d1cf671c8bc0217615150a56b865b288552d5eda6c6a36888ed14284531ad2827b8f8a02148556fd622a5394f964342243014a44dc19aeab0feca9 12.1-robolectric-8229987-i7 pom
747d403cd1e80a898a9ffb917920ce094216312b3dabaa312410e100647102b4141d2fbd1efca32251308e713fd69dca72c0971f93f7d6f1247d19a13cbac4ef 12.1-robolectric-8229987-i7 jar
c9df74b02f9ed13b1797ab0d4e3e8deae2a1d1d40cc4de8f22d318830de438c6bdccf1385b4f76e72585f523af3bfc474de485dd47cd9e3aa4673dc468833a0f 13-robolectric-9030017-i7 pom
0ffcb15c867dcfd87e57b6eef601067de84d23db0e818f8ea8a6035745482a144e91eb65a7f532dd9614ce27eba67204b117b7185058c2aac074dcb26e62acc9 13-robolectric-9030017-i7 jar
fb97a3028bb1eb4c4b3d1ab9c23c8b6b245842139f76194afc16afe002a212c2f93baff400a83cb6f35e525d0753e5b13aeda172fbdf0f628b25d21aa4a065d6 14-robolectric-10818077-i7 pom
7cdc0b1306e7865f1acd25a363073149654caee5b8e278c5ae37ff4724185724eff39f0b0111800b521e640bb28698d9d2e655134a801569a0f07470e7b5f455 14-robolectric-10818077-i7 jar
4e037cbec660473b8b06c785db7761a2fb97762c514638719d5c85fcc323f1b359f3592468acbb9045dfcee7d08c70be2ca15f5ee6f4a42f9740d2f6f996028f 15-robolectric-14663667-2-i7 pom
e2eaa7eb7ddc939e24b3d34205cb727469e979d4228a2b16a28436f8f62605a15991b701b202e5b3dfc36a6a9b4d19538d4f37a0b92275d9eccf380561df8145 15-robolectric-14663667-2-i7 jar
FILES
