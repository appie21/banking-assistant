rootProject.name = "banking-assistant"

// Five components (vendored from the standalone repos) plus the app that wires them together.
listOf("fintech-domain", "rag", "guard", "spend", "genai", "assistant").forEach {
    include(it)
    project(":$it").projectDir = file("modules/$it")
}
