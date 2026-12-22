pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS); repositories { google(); mavenCentral() } }
rootProject.name = "EBTTEstudos"
include(":app")

// Diagnóstico temporário: publica a causa da falha no próprio repo,
// porque o log do Actions exige login para leitura externa.
gradle.buildFinished {
    val falha = failure
    if (falha != null) {
        try {
            val msg = ProcessBuilder("git", "log", "-1", "--format=%s")
                .directory(rootDir).start().inputStream.bufferedReader().readText()
            if (!msg.contains("build-error-log")) {
                val sb = StringBuilder()
                var e: Throwable? = falha
                while (e != null) {
                    sb.append(e.javaClass.name).append(": ").append(e.message).append("\n")
                    e = e.cause
                }
                java.io.File(rootDir, "build-error.txt").writeText(sb.toString())
                fun git(vararg args: String) {
                    ProcessBuilder(listOf("git") + args).directory(rootDir)
                        .redirectErrorStream(true).start().waitFor()
                }
                git("config", "user.email", "build@ebtt.local")
                git("config", "user.name", "EBTT Build")
                git("add", "build-error.txt")
                git("commit", "-m", "build-error-log")
                git("push")
            }
        } catch (ex: Exception) {
            println("diagnostico falhou: ${ex.message}")
        }
    }
}
