# Sourced from the patched upstream directory by both Android runtime builds.
# anet v0.0.5 aliases two private IPv6 caches using go:linkname. Go rejects
# those aliases. Keep anet's Android interface enumeration but leave its cache
# variables package-local. Never disable the linker's checks for other packages.
android_go_flags=()
if grep -Eq '^[[:space:]]*github[.]com/wlynxg/anet[[:space:]]+v0[.]0[.]5([[:space:]]|$)' go.mod; then
  module=github.com/wlynxg/anet
  grep -Fxq "$module v0.0.5 h1:J3VJGi1gvo0JwZ/P1/Yc/8p63SoW98B5dHkYDmpgvvU=" go.sum
  compat_dir=$(mktemp -d)
  trap 'rm -rf -- "$compat_dir"' EXIT
  go mod download "$module@v0.0.5"
  original="$(go env GOMODCACHE)/$module@v0.0.5"
  mkdir "$compat_dir/anet"
  cp "$original"/*.go "$original/go.mod" "$original/LICENSE" "$compat_dir/anet/"
  # Modify a private copy only. The module cache and pinned source stay intact.
  cache='//go:linkname zoneCache net.zoneCache'
  socket_cache='//go:linkname zoneCacheX golang.org/x/net/internal/socket.zoneCache'
  grep -Fxq "$cache" "$original/interface_android.go"
  grep -Fxq "$socket_cache" "$original/interface_android.go"
  grep -Fxv -e "$cache" -e "$socket_cache" "$original/interface_android.go" > "$compat_dir/adapted.go"
  mv -f "$compat_dir/adapted.go" "$compat_dir/anet/interface_android.go"
  cp go.mod "$compat_dir/android.mod"
  cp go.sum "$compat_dir/android.sum"
  go mod edit -modfile="$compat_dir/android.mod" -replace="$module@v0.0.5=$compat_dir/anet"
  android_go_flags=("-modfile=$compat_dir/android.mod" -mod=readonly)
  echo 'Applied Android interface compatibility for anet v0.0.5'
fi
