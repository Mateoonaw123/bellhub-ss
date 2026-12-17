plugins { java }
java { toolchain.languageVersion.set(JavaLanguageVersion.of(21)) }
repositories { mavenLocal(); mavenCentral(); maven("https://libraries.minecraft.net") }
dependencies {
    compileOnly("io.papermc.paper:paper-api:1.21.4-R0.1-SNAPSHOT")
    compileOnly(files("lib/orig.jar"))
}
tasks.withType<JavaCompile> { options.encoding = "UTF-8"; options.release.set(21) }
