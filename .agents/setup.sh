#!/usr/bin/env bash
set -euo pipefail

# Configure Gradle to route Maven Central requests through Google's GCS mirror
# to avoid HTTP 429 rate limits from repo.maven.apache.org in cloud environments.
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
    def mirror = repos.maven {
        name = "GoogleMavenCentralMirror"
        url = gcsMirrorUrl
    }
    repos.remove(mirror)
    repos.addFirst(mirror)
}

gradle.settingsEvaluated { Settings settings ->
    configureRepos(settings.pluginManagement.repositories)
    configureRepos(settings.dependencyResolutionManagement.repositories)
}
EOF

# Accept Android SDK licenses and install required SDK platform, build-tools, and NDK
# matching gradle/mihon.versions.toml.
set +o pipefail
yes | sdkmanager --licenses >/dev/null 2>&1 || true
set -o pipefail

sdkmanager --install \
    "platforms;android-37.2" \
    "build-tools;37.0.0" \
    "ndk;29.0.14206865"

# Warm up the Gradle wrapper distribution.
sh ./gradlew --version
