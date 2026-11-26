//go:build android

package main

/*
#include <sys/prctl.h>

static int wasDumpable = -1;

// Runs before the Go runtime starts in this binary so Go can read
// /proc/self/auxv and detect hardware AES/crypto instructions even when
// launched from a non-dumpable release app process.
__attribute__((constructor(101), used))
static void openAuxv(void) {
	wasDumpable = prctl(PR_GET_DUMPABLE);
	if (wasDumpable == 0) {
		prctl(PR_SET_DUMPABLE, 1);
	}
}

static void closeAuxv(void) {
	if (wasDumpable == 0) {
		prctl(PR_SET_DUMPABLE, 0);
	}
}
*/
import "C"

import (
	_ "embed"
	"os"
	"path/filepath"
	"strings"
)

//go:embed extra-roots.pem
var extraRoots []byte

const (
	apexCerts   = "/apex/com.android.conscrypt/cacerts"
	systemCerts = "/system/etc/security/cacerts"
	userCerts   = "/data/misc/keychain/certs-added"
)

func init() { C.closeAuxv() }

// prepareAndroidRuntime points Go's TLS verifier at Android's updatable
// root CA store plus bundled extraRoots before the daemon dials upstream.
func prepareAndroidRuntime(dataDir string) error {
	if err := os.MkdirAll(dataDir, 0o700); err != nil {
		return err
	}
	file := filepath.Join(dataDir, "extra-roots.pem")
	if err := os.WriteFile(file, extraRoots, 0o600); err != nil {
		return err
	}
	store := systemCerts
	if _, err := os.Stat(apexCerts); err == nil {
		store = apexCerts
	}
	if err := os.Setenv("SSL_CERT_DIR", strings.Join([]string{store, userCerts}, ":")); err != nil {
		return err
	}
	return os.Setenv("SSL_CERT_FILE", file)
}
