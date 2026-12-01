#!/usr/bin/env bash
set -euo pipefail

if ! command -v sdkmanager >/dev/null 2>&1; then
    echo "ERROR: sdkmanager not found on PATH. Ensure ANDROID_HOME/cmdline-tools/latest/bin is installed." >&2
    exit 1
fi

# Read Android SDK compile version and NDK version from gradle/mihon.versions.toml
# so this setup script stays automatically aligned with project version bumps.
VERSIONS_TOML="gradle/mihon.versions.toml"
SDK_COMPILE="$(grep -E '^android-sdk-compile\s*=' "${VERSIONS_TOML}" | sed -E 's/.*"([^"]+)".*/\1/')"
NDK_VERSION="$(grep -E '^android-ndk\s*=' "${VERSIONS_TOML}" | sed -E 's/.*"([^"]+)".*/\1/')"
SDK_MAJOR="${SDK_COMPILE%%.*}"

if [[ -z "${SDK_COMPILE}" || -z "${NDK_VERSION}" ]]; then
    echo "ERROR: Failed to parse android-sdk-compile or android-ndk from ${VERSIONS_TOML}" >&2
    exit 1
fi

# Prepend Google's GCS Maven Central mirror while retaining Maven Central as fallback
# so cloud VMs avoid HTTP 429 rate limits without losing access to brand-new artifacts.
mkdir -p "${HOME}/.gradle/init.d"
cat <<'EOF' > "${HOME}/.gradle/init.d/maven-central-mirror.gradle"
def gcsMirrorUrl = "https://maven-central.storage-download.googleapis.com/maven2/"

def configureRepos = { RepositoryHandler repos ->
    repos.all { ArtifactRepository repo ->
        if (repo instanceof MavenArtifactRepository) {
            def url = repo.url.toString()
            if (url.startsWith("https://repo.maven.apache.org/maven2") ||
                url.startsWith("https://repo1.maven.org/maven2")) {
                repo.setUrl(gcsMirrorUrl)
            }
        }
    }
    if (repos.findByName("GoogleMavenCentralMirror") == null) {
        def mirror = repos.maven {
            name = "GoogleMavenCentralMirror"
            url = gcsMirrorUrl
        }
        repos.remove(mirror)
        repos.addFirst(mirror)
    }
}

gradle.settingsEvaluated { Settings settings ->
    configureRepos(settings.pluginManagement.repositories)
    configureRepos(settings.dependencyResolutionManagement.repositories)
}
EOF

# Accept Android SDK licenses and install required SDK platform, build-tools, and NDK.
set +o pipefail
yes | sdkmanager --licenses >/dev/null 2>&1 || true
set -o pipefail

sdkmanager --install \
    "platforms;android-${SDK_COMPILE}" \
    "build-tools;${SDK_MAJOR}.0.0" \
    "ndk;${NDK_VERSION}"

# Warm up the Gradle wrapper distribution.
sh ./gradlew --version
