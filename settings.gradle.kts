pluginManagement {
    repositories {
        google()
        // GitHub-hosted runners share IPs that Maven Central rate-limits
        // (403/429). Prefer Google's Central mirror on Actions; keep Central
        // as fallback when the mirror lags a newly published artifact.
        if (System.getenv("GITHUB_ACTIONS") == "true") {
            maven("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        if (System.getenv("GITHUB_ACTIONS") == "true") {
            maven("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
    }
}

rootProject.name = "Navi"
include(":app")

// CoMaps drape (Phase 6): the :comaps-sdk library packages the Java/res/assets of
// the pinned CoMaps checkout (android/sdk) WITHOUT that module's CMake -- Navi
// already stages liborganicmaps.so under app/src/main/jniLibs. The module is
// only included when the gitignored checkout exists (same lookup order as
// scripts/stage-comaps-data-assets.sh); otherwise the app builds without drape
// and falls back to MapLibre. Disable explicitly with -Pnavi.comapsDrape=false.
run {
    val enabled =
        providers
            .gradleProperty("navi.comapsDrape")
            .orElse("true")
            .get()
            .equals("true", ignoreCase = true)
    if (!enabled) return@run
    val root = rootDir
    val envSrc = System.getenv("NAVI_COMAPS_SRC")
    val pinSha =
        runCatching {
            Regex("\"sha\"\\s*:\\s*\"([0-9a-f]+)\"")
                .find(File(root, "third_party/comaps.pin.json").readText())
                ?.groupValues
                ?.get(1)
                ?.take(8)
        }.getOrNull()
    // Worktrees live under …/Navi-worktrees/<name>, so parent.parent is the
    // github-projects root that holds Navi-local-artifacts and the main Navi clone.
    val projectsRoot = root.parentFile?.parentFile
    val candidates =
        listOfNotNull(
            envSrc?.let { File(it) },
            File(root, "third_party/comaps"),
            pinSha?.let { File(root.parentFile, "Navi-local-artifacts/comaps-$it") },
            pinSha?.let { projectsRoot?.let { pr -> File(pr, "Navi-local-artifacts/comaps-$it") } },
            projectsRoot?.let { File(it, "Navi/third_party/comaps") },
        )
    val sdkDir =
        candidates
            .map { File(it, "android/sdk") }
            .firstOrNull { File(it, "src/main/java/app/organicmaps/sdk/Framework.java").isFile }
    if (sdkDir != null) {
        include(":comaps-sdk")
        gradle.extra["naviComapsSdkDir"] = sdkDir.absolutePath
    }
}
