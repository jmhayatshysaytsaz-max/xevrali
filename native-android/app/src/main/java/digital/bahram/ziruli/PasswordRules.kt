package digital.bahram.ziruli

/**
 * Client-side baseline for newly created or changed passwords.
 * Supabase Auth remains the authority; this is not a substitute for server-side password policy.
 */
fun isGConnectPasswordStrong(password: String): Boolean =
    password.length >= 8 && password.any { it.isLetter() } && password.any { it.isDigit() }

/**
 * Backward-compatible alias for an existing screen call site.
 * Keep the old symbol until all legacy-named UI files are safely migrated.
 */
@Deprecated("Use isGConnectPasswordStrong")
fun isZiruliPasswordStrong(password: String): Boolean =
    isGConnectPasswordStrong(password)
