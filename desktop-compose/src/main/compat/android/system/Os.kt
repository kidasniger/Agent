package android.system

/** Os Android (Posix) → java.nio.file. */
object Os {
    @JvmStatic fun chmod(path: String, mode: Int) {
        runCatching {
            val perms = java.nio.file.attribute.PosixFilePermissions.fromString(
                java.lang.Integer.toOctalString(mode).padStart(3, '0')
                    .let { oct ->
                        // mode 0x1C0 = 0700 ; conversion octal → rwx
                        oct.takeLast(3).mapIndexed { i, c -> c }
                            .joinToString("") { ch ->
                                when (ch) {
                                    '7' -> "rwx"; '6' -> "rw-"; '5' -> "r-x"; '4' -> "r--"
                                    '3' -> "-wx"; '2' -> "-w-"; '1' -> "--x"; else -> "---"
                                }
                            }
                    }
            )
            java.nio.file.Files.setPosixFilePermissions(java.nio.file.Path.of(path), perms)
        }
    }
    @JvmStatic fun symlink(target: String, link: String) {
        runCatching { java.nio.file.Files.createSymbolicLink(java.nio.file.Path.of(link), java.nio.file.Path.of(target)) }
    }
}
