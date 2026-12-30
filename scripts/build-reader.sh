#!/bin/sh
# Builds the book reader page of the phone app into mobile/src/main/assets/reader.
#
# The page is the server repository's native reader (web/reader-native.html and what it imports: MPL-2.0, with
# foliate-js under MIT and zip.js under BSD), taken at the commit pinned below, so a book pages and saves its place as
# in the web app. The built files are checked in; this script remakes them, and BookReaderAssetsTest fails when they
# were changed by hand. scripts/reader-page.patch is applied on top; drop it
# when the pinned commit has the fix. Needs git, node, npm, patch, and the network for `npm ci`.
#
#   scripts/build-reader.sh [PATH-TO-AN-ANTRESOL-CLONE]
#
# Without a path the repository is cloned. To move to a newer reader, change COMMIT, run the script and commit both.
set -eu

COMMIT=74f668ddd5e6cfa983487e88c928c77899095099
REPO_URL=https://github.com/antresol-app/antresol.git

root=$(cd "$(dirname "$0")/.." && pwd)
out=$root/mobile/src/main/assets/reader
work=$(mktemp -d)
work=$(cd "$work" && pwd -P)
trap 'rm -rf "$work"' EXIT

if [ $# -ge 1 ]; then
	src=$1
else
	git clone -q --no-checkout "$REPO_URL" "$work/repo"
	src=$work/repo
fi
git -C "$src" cat-file -e "$COMMIT^{commit}" || { echo "build-reader: $src has no commit $COMMIT" >&2; exit 1; }

tree=$work/tree
mkdir "$tree"
git -C "$src" archive "$COMMIT" LICENSING.md scripts/check-mpl-zone.mjs web addonkit | tar -x -C "$tree"
# what the page needs on a phone and the pinned commit does not have yet (each hunk says why)
patch -s -p1 -d "$tree" <"$root/scripts/reader-page.patch"
(cd "$tree/web" && npm ci --ignore-scripts --no-audit --no-fund --silent)
# every module of the page is MPL-2.0, MIT or BSD: no AGPL code goes into the app
node "$tree/scripts/check-mpl-zone.mjs" "$tree"
# not minified: what ships can be read, and a diff of it says what changed
(cd "$tree/web" && npx --no-install vite build --config vite.reader-native.config.ts --minify false --logLevel warn)

rm -rf "$out"
mkdir -p "$out/licenses"
cp -R "$tree/apple/VaultKit/Sources/VaultReaderWeb/Resources/reader/." "$out/"
foliate=$tree/web/src/vendor/foliate
sed -n '/^Mozilla Public License Version 2.0$/,$p' "$tree/web/src/reader/LICENSE" >"$out/licenses/MPL-2.0.txt"
cp "$foliate/LICENSE" "$out/licenses/foliate-js.txt"
cp "$foliate/vendor/zip.js.LICENSE" "$out/licenses/zip.js.txt"
cp "$foliate/vendor/fflate.js.LICENSE" "$out/licenses/fflate.txt"
cat >"$out/NOTICE.txt" <<NOTICE
The book reader page in this folder is built from the Antresol server's repository:
  $REPO_URL
  commit $COMMIT
  (vite build --config web/vite.reader-native.config.ts --minify false)
with this repository's scripts/reader-page.patch applied to it.

Its own files (web/reader-native.html, web/src/reader/) are under the Mozilla Public License 2.0; their source form is
in that repository at that commit. LICENSING.md there lists them one by one.

It contains foliate-js (MIT, https://github.com/johnfactotum/foliate-js), zip.js (BSD-3-Clause) and fflate (MIT).
The licence texts are in licenses/.
NOTICE
(cd "$out" && find . -type f ! -name SHA256SUMS | LC_ALL=C sort | sed 's#^\./##' | while IFS= read -r f; do
	shasum -a 256 "$f"
done >SHA256SUMS)
echo "build-reader: $(find "$out" -type f | wc -l | tr -d ' ') files in $out"
