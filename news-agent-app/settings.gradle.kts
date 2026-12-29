pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "news-agent-app"
include(":core", ":app")

// The on-device matching library is its own project. Point -PmlDir at it if it lives elsewhere.
includeBuild(providers.gradleProperty("mlDir").getOrElse("../news-agent-ml"))
