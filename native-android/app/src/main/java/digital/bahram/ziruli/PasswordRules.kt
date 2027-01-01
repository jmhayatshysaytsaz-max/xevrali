package digital.bahram.ziruli

/**
 * Client-side baseline for newly created or changed passwords.
 * Supabase Auth remains the authority; this is not a substitute for server-side password policy.
 */
fun isGConnectPasswordStrong(password: String): Boolean =
    password.length >= 8 && password.any { it.isLetter() } && password.any { it.isDigit() }
