#!/usr/bin/env bash
set -euo pipefail

ANDROID_HOME="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"
export ANDROID_HOME
export ANDROID_SDK_ROOT="${ANDROID_HOME}"
export PATH="${ANDROID_HOME}/cmdline-tools/latest/bin:${ANDROID_HOME}/platform-tools:${PATH}"

if ! command -v sdkmanager >/dev/null 2>&1; then
    echo "sdkmanager not found — downloading Android command-line tools into ${ANDROID_HOME}..."
    mkdir -p "${ANDROID_HOME}/cmdline-tools"
    TMP_ZIP="$(mktemp /tmp/android-cmdline-tools.XXXXXX.zip)"
    curl -fsSL "https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip" -o "${TMP_ZIP}"
    TMP_DIR="$(mktemp -d /tmp/android-cmdline-tools.XXXXXX)"
    unzip -q "${TMP_ZIP}" -d "${TMP_DIR}"
    rm -rf "${ANDROID_HOME}/cmdline-tools/latest"
    mv "${TMP_DIR}/cmdline-tools" "${ANDROID_HOME}/cmdline-tools/latest"
    rm -rf "${TMP_ZIP}" "${TMP_DIR}"
fi

# Ensure Gradle finds the SDK automatically without needing ANDROID_HOME exported in every shell.
printf 'sdk.dir=%s\n' "${ANDROID_HOME}" > local.properties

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

# Align local Java toolchain with GitHub Actions CI (Temurin JDK 25).
JDK25_DIR="${HOME}/.jdks/temurin-25"
if [[ ! -x "${JDK25_DIR}/bin/java" ]]; then
    echo "Installing Temurin JDK 25 into ${JDK25_DIR}..."
    mkdir -p "${JDK25_DIR}"
    ARCH="$(uname -m)"
    case "${ARCH}" in
        x86_64|amd64) ADOPTIUM_ARCH="x64" ;;
        aarch64|arm64) ADOPTIUM_ARCH="aarch64" ;;
        *) echo "Unsupported architecture for Adoptium JDK 25: ${ARCH}" >&2; exit 1 ;;
    esac
    TMP_JDK="$(mktemp /tmp/temurin-jdk25.XXXXXX.tar.gz)"
    curl -fsSL "https://api.adoptium.net/v3/binary/latest/25/ga/linux/${ADOPTIUM_ARCH}/jdk/hotspot/normal/eclipse?project=jdk" -o "${TMP_JDK}"
    tar -xzf "${TMP_JDK}" -C "${JDK25_DIR}" --strip-components=1
    rm -f "${TMP_JDK}"
fi
export JAVA_HOME="${JDK25_DIR}"
export PATH="${JAVA_HOME}/bin:${PATH}"

mkdir -p "${HOME}/.gradle"
touch "${HOME}/.gradle/gradle.properties"
if grep -q '^org\.gradle\.java\.home=' "${HOME}/.gradle/gradle.properties"; then
    sed -i "s|^org\.gradle\.java\.home=.*|org.gradle.java.home=${JAVA_HOME}|" "${HOME}/.gradle/gradle.properties"
else
    printf '\norg.gradle.java.home=%s\n' "${JAVA_HOME}" >> "${HOME}/.gradle/gradle.properties"
fi

# Warm up the Gradle wrapper distribution.
sh ./gradlew --version
