// Primero el espejo de Maven Central que mantiene Google: el original rechaza (429) muchas descargas hechas desde la nube.
pluginManagement { repositories { google(); maven("https://maven-central.storage-download.googleapis.com/maven2/"); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); maven("https://maven-central.storage-download.googleapis.com/maven2/"); mavenCentral() } }
rootProject.name = "conquista"
include(":engine", ":trainer")
// Sin SDK de Android se pueden usar igual el motor y el entrenador.
if (System.getenv("ANDROID_HOME") != null || file("local.properties").exists()) include(":app")
