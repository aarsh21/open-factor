pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "OpenFactor"
include(":app", ":core", ":coreConsumer")
// An external-origin provider fixture for opt-in Health Connect integration checks.
include(":healthFixture")
// Release-build journeys and timings; see docs/open-factor/PERFORMANCE.md. No app or CI task depends on it.
include(":benchmark")
