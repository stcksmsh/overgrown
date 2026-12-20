// Adds :engine-sim:engineTrace to a main checkout without changing its build. -PtraceArgs="<out> <seed> <start> <sha>".
gradle.afterProject {
    if (path == ":engine-sim") {
        val main = extensions.getByType(SourceSetContainer::class.java).getByName("main")
        tasks.register("engineTrace", JavaExec::class.java) {
            classpath = main.runtimeClasspath
            mainClass.set("com.kostavukicevic.plants.sim.TraceKt")
            args((findProperty("traceArgs") as String).split(' '))
        }
    }
}
