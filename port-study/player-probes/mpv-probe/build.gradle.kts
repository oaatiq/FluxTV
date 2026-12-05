plugins { kotlin("jvm") version "2.0.21"; application }
kotlin { jvmToolchain(21) }
dependencies { implementation("net.java.dev.jna:jna:5.15.0") }
application { mainClass.set("MpvProbeKt") }
