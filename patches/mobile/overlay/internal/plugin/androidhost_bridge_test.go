//go:build androidhost

package plugin

import (
	"bytes"
	"context"
	"encoding/base64"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"sync/atomic"
	"testing"
	"time"

	"github.com/yetone/magpie/internal/mobilepolicy"
)

func TestAndroidHostBridgePreludeCarriesTheKeyAsItsBase64Alone(t *testing.T) {
	const secret = "bridge-key-value-that-must-not-appear-raw"
	prelude := string(bridgePrelude(secret))
	if !bytes.Contains([]byte(prelude), []byte(base64.StdEncoding.EncodeToString([]byte(secret)))) {
		t.Fatal("the prelude doesn't carry the key as its base64")
	}
	if bytes.Contains([]byte(prelude), []byte(secret)) {
		t.Fatal("the prelude carries the key raw")
	}
}

func TestAndroidHostHostJSScriptCarriesTheBridge(t *testing.T) {
	if !mobilepolicy.FullAdmin {
		t.Fatal("the bridge must only run under the Android host policy")
	}
	const key = "synthetic-plugin-gateway-key"
	ConfigureAndroidHostBridge(func() (string, error) { return key, nil }, func() bool { return false })
	t.Cleanup(func() { ConfigureAndroidHostBridge(nil, nil) })
	js := mobileHostJS()
	if !bytes.HasPrefix(js, []byte("// magpie's Android host bridge")) {
		t.Fatal("the bridge prelude is not before host.js")
	}
	if !bytes.HasSuffix(js, hostJS) {
		t.Fatal("host.js itself was changed")
	}
	if bytes.Contains(js, []byte(key)) {
		t.Fatal("the host script carries the key raw")
	}
	for _, want := range []string{"MAGPIE_ADDR", "Bearer "} {
		if !bytes.Contains(js, []byte(want)) {
			t.Fatalf("the bridge prelude lacks %q", want)
		}
	}
	if bytes.Contains(js, []byte("__MAGPIE_BRIDGE_KEY__")) {
		t.Fatal("the bridge left an unresolved credential placeholder")
	}
}

func TestAndroidHostBridgeRefreshBypassesPluginRestartBackoff(t *testing.T) {
	for _, reason := range []string{"expiry", "recovery"} {
		t.Run(reason, func(t *testing.T) {
			sandbox(t)
			var secret atomic.Value
			secret.Store("old-synthetic-bridge-key")
			var refresh atomic.Bool
			var accepted atomic.Int64
			server := httptest.NewServer(http.HandlerFunc(func(response http.ResponseWriter, request *http.Request) {
				if request.Header.Get("Authorization") != "Bearer "+secret.Load().(string) {
					response.WriteHeader(http.StatusUnauthorized)
					return
				}
				accepted.Add(1)
				_, _ = response.Write([]byte("ok"))
			}))
			t.Cleanup(server.Close)
			t.Setenv("MAGPIE_ADDR", server.Listener.Addr().String())
			folder := t.TempDir()
			ConfigureAndroidHostBridge(
				func() (string, error) { return secret.Load().(string), nil },
				func() bool { return refresh.Swap(false) },
			)
			t.Cleanup(func() {
				Settle()
				ConfigureAndroidHostBridge(nil, nil)
				bridgeRestart.Store(false)
			})
			files := map[string]string{
				"package.json": `{"name":"bridge-refresh-fixture","version":"1.0.0","main":"index.js"}`,
				"index.js": `export default async () => {
  const response = await fetch("http://" + process.env.MAGPIE_ADDR + "/bridge")
  if (!response.ok || await response.text() !== "ok") throw new Error("bridge request refused")
  return {}
}
`,
			}
			for name, body := range files {
				if err := os.WriteFile(filepath.Join(folder, name), []byte(body), 0o600); err != nil {
					t.Fatal(err)
				}
			}
			ctx, cancel := context.WithTimeout(context.Background(), time.Minute)
			defer cancel()
			if _, err := Add(ctx, folder); err != nil {
				t.Fatal(err)
			}
			initial, err := get(ctx)
			if err != nil {
				t.Fatal(err)
			}
			before := accepted.Load()
			if before == 0 {
				t.Fatal("the initial host did not authenticate with its bridge key")
			}
			staleStop()
			hostMu.Lock()
			stale.n = 20
			hostMu.Unlock()
			hostStale.Store(true)
			unchanged, err := get(ctx)
			if err != nil || unchanged != initial || accepted.Load() != before {
				t.Fatal("a plugin change ignored the restart backoff", err)
			}
			secret.Store("new-synthetic-bridge-key")
			if reason == "expiry" {
				refresh.Store(true)
			} else {
				AndroidHostBridgeChanged()
			}
			replaced, err := get(ctx)
			if err != nil || replaced == initial || accepted.Load() != before+1 {
				t.Fatal("the credential change did not start an authenticated replacement host", err)
			}
			for _, loaded := range replaced.loaded {
				if loaded.Error != "" {
					t.Fatal("the replacement plugin failed", loaded.Error)
				}
			}
		})
	}
}
