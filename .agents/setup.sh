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

# Match CI's Java toolchain: the workflows build with Temurin JDK 25
# (actions/setup-java@v6, java-version 25 — see .github/workflows/unit-tests.yml),
# while the cloud VM's default JDK is 21. Install Temurin 25 under ~/.jdks and
# select it so local agent builds run the same JDK as CI.
JDK25_HOME="${HOME}/.jdks/temurin-25"
if [[ ! -x "${JDK25_HOME}/bin/java" ]]; then
    echo "Temurin JDK 25 not found — downloading it into ${JDK25_HOME}..."
    case "$(uname -m)" in
        x86_64|amd64)  ADOPTIUM_ARCH="x64" ;;
        aarch64|arm64) ADOPTIUM_ARCH="aarch64" ;;
        *) echo "ERROR: Unsupported architecture for Temurin JDK 25: $(uname -m)" >&2; exit 1 ;;
    esac
    TMP_TGZ="$(mktemp /tmp/temurin-jdk25.XXXXXX.tar.gz)"
    curl -fsSL "https://api.adoptium.net/v3/binary/latest/25/ga/linux/${ADOPTIUM_ARCH}/jdk/hotspot/normal/eclipse" -o "${TMP_TGZ}"
    mkdir -p "${JDK25_HOME}"
    tar -xzf "${TMP_TGZ}" -C "${JDK25_HOME}" --strip-components=1
    rm -f "${TMP_TGZ}"
fi
export JAVA_HOME="${JDK25_HOME}"
export PATH="${JAVA_HOME}/bin:${PATH}"

# Persist the choice beyond this script's own shell: Gradle honours
# org.gradle.java.home from ~/.gradle/gradle.properties even in shells where
# JAVA_HOME was never exported.
mkdir -p "${HOME}/.gradle"
touch "${HOME}/.gradle/gradle.properties"
if grep -q '^org\.gradle\.java\.home=' "${HOME}/.gradle/gradle.properties"; then
    sed -i "s|^org\.gradle\.java\.home=.*|org.gradle.java.home=${JAVA_HOME}|" "${HOME}/.gradle/gradle.properties"
else
    printf '\norg.gradle.java.home=%s\n' "${JAVA_HOME}" >> "${HOME}/.gradle/gradle.properties"
fi

# Warm up the Gradle wrapper distribution.
sh ./gradlew --version
