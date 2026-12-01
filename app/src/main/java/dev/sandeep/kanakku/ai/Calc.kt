package dev.sandeep.kanakku.ai

/** A tiny, safe calculator for the sums people say: digits, decimals, + - * / and brackets. */
object Calc {
    /** Result rounded to paise, or null if the text isn't a valid sum or divides by zero. */
    fun eval(text: String): Double? {
        val s = text.replace(" ", "").replace(",", "").replace("×", "*").replace("x", "*").replace("÷", "/")
        if (s.isEmpty() || s.any { !(it.isDigit() || it in ".+-*/()") }) return null
        val p = Parser(s)
        val v = runCatching { p.expr() }.getOrNull() ?: return null
        if (p.i != s.length || v.isNaN() || v.isInfinite()) return null
        return Math.round(v * 100) / 100.0
    }

    /** "23000/4" → "23000 ÷ 4" for the note. */
    fun pretty(text: String): String =
        text.replace(" ", "").replace("*", " × ").replace("/", " ÷ ").replace("+", " + ").replace(Regex("(?<=\\d)-"), " − ")

    private class Parser(val s: String) {
        var i = 0
        fun expr(): Double {
            var v = term()
            while (i < s.length && (s[i] == '+' || s[i] == '-')) { val op = s[i++]; val r = term(); v = if (op == '+') v + r else v - r }
            return v
        }
        fun term(): Double {
            var v = factor()
            while (i < s.length && (s[i] == '*' || s[i] == '/')) {
                val op = s[i++]; val r = factor()
                if (op == '/' && r == 0.0) throw ArithmeticException()
                v = if (op == '*') v * r else v / r
            }
            return v
        }
        fun factor(): Double {
            if (s[i] == '(') { i++; val v = expr(); require(s[i++] == ')'); return v }
            if (s[i] == '-') { i++; return -factor() }
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            return s.substring(start, i).toDouble()
        }
    }
}
