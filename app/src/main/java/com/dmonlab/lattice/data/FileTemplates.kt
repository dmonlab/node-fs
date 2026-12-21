package com.dmonlab.lattice.data

data class FileTemplate(
    val id: String,
    val label: String,
    val extension: String,
    val defaultFileName: String,
    val content: String,
)

/** Starter files offered by "New file". Content is plain UTF-8. */
object FileTemplates {
    val all: List<FileTemplate> = listOf(
        FileTemplate(
            id = "blank",
            label = "Blank file",
            extension = ".txt",
            defaultFileName = "untitled.txt",
            content = "",
        ),
        FileTemplate(
            id = "note",
            label = "Markdown note",
            extension = ".md",
            defaultFileName = "note.md",
            content = "# New note\n\nStart writing here…\n",
        ),
        FileTemplate(
            id = "text",
            label = "Text document",
            extension = ".txt",
            defaultFileName = "document.txt",
            content = "New document\n",
        ),
        FileTemplate(
            id = "kotlin",
            label = "Kotlin source",
            extension = ".kt",
            defaultFileName = "Main.kt",
            content = "fun main() {\n    println(\"Hello, Lattice!\")\n}\n",
        ),
        FileTemplate(
            id = "python",
            label = "Python script",
            extension = ".py",
            defaultFileName = "script.py",
            content = "def main():\n    print(\"Hello, Lattice!\")\n\n\nif __name__ == \"__main__\":\n    main()\n",
        ),
        FileTemplate(
            id = "json",
            label = "JSON data",
            extension = ".json",
            defaultFileName = "data.json",
            content = "{\n  \"name\": \"untitled\"\n}\n",
        ),
        FileTemplate(
            id = "html",
            label = "HTML page",
            extension = ".html",
            defaultFileName = "index.html",
            content = "<!doctype html>\n<html lang=\"en\">\n<head>\n  <meta charset=\"utf-8\">\n  <meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n  <title>New page</title>\n</head>\n<body>\n  <h1>Hello, Lattice!</h1>\n</body>\n</html>\n",
        ),
    )

    fun byId(id: String): FileTemplate = all.firstOrNull { it.id == id } ?: all.first()

    /** Adds the template's extension when the typed name has no extension at all. */
    fun resolveName(rawName: String, template: FileTemplate): String {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) return ""
        val hasDot = trimmed.substringAfterLast('/').contains('.')
        return if (hasDot) trimmed else trimmed + template.extension
    }
}
