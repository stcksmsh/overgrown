// SPDX-License-Identifier: GPL-3.0-only
// Runs the spring-learning experiments (docs/research/spring-learning.md) without a task in the build:
//   ./gradlew -I engine-sim/tools/spring-learning.init.gradle.kts :engine-sim:springLearning
// Writes docs/research/spring-learning/results.md. Research only; nothing the app or the committed reports use.

gradle.afterProject {
    if (path == ":engine-sim") {
        val main = extensions.getByType(SourceSetContainer::class.java).getByName("main")
        val out = rootProject.layout.projectDirectory.file("docs/research/spring-learning/results.md").asFile.path
        tasks.register("springLearning", JavaExec::class.java) {
            classpath = main.runtimeClasspath
            mainClass.set("com.kostavukicevic.plants.sim.SpringLearningKt")
            args(out)
        }
    }
}
