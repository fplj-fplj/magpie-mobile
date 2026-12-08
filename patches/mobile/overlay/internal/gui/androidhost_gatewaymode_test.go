//go:build androidhost

package gui

import (
	"path/filepath"
	"testing"

	"github.com/yetone/magpie/internal/settings"
)

func TestAndroidHostGatewayModeStaysConsistentOnStateRefresh(t *testing.T) {
	directory := t.TempDir()
	t.Setenv("HOME", directory)
	t.Setenv("USERPROFILE", directory)
	t.Setenv("XDG_CONFIG_HOME", filepath.Join(directory, "config"))
	t.Setenv("XDG_CACHE_HOME", filepath.Join(directory, "cache"))
	previousAgents, previousContainer, previousFlag := agentsHere, containerKept, WebGateway.Load()
	agentsHere = func() bool { return false }
	containerKept = func() bool { return false }
	t.Cleanup(func() {
		agentsHere, containerKept = previousAgents, previousContainer
		WebGateway.Store(previousFlag)
	})
	for _, scenario := range []struct {
		name string
		mode string
		flag bool
		want bool
	}{
		{name: "automatic"},
		{name: "explicit-on", mode: "on", want: true},
		{name: "explicit-off-overrides-flag", mode: "off", flag: true},
		{name: "gateway-flag", flag: true, want: true},
	} {
		t.Run(scenario.name, func(t *testing.T) {
			configuration := settings.Load()
			configuration.GatewayMode = scenario.mode
			if err := settings.Save(configuration); err != nil {
				t.Fatal(err)
			}
			WebGateway.Store(scenario.flag)
			if boot, _ := gatewayMode(true); boot != scenario.want {
				t.Fatalf("boot gateway mode = %v, want %v", boot, scenario.want)
			}
			for _, found := range []int{0, 1} {
				state := stateGatewayMode(true, found)
				if state == nil || *state != scenario.want {
					t.Fatalf("state gateway mode with %d agents = %v, want %v", found, state, scenario.want)
				}
			}
			if state := stateGatewayMode(false, 0); state != nil {
				t.Fatalf("the native window returned a gateway mode: %v", *state)
			}
		})
	}
}
