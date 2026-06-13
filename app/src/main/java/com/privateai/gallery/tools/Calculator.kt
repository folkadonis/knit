package com.privateai.gallery.tools

import kotlin.math.pow

/**
 * Minimal arithmetic expression evaluator. Supports `+ - * / ^ %`, unary `-`,
 * parentheses, integer and decimal literals, and the constants `pi` and `e`.
 * Anything else (variables, functions) raises [IllegalArgumentException].
 *
 * Implemented with the shunting-yard algorithm — fast, single-pass, no deps.
 */
object Calculator {

    fun evaluate(expression: String): Double {
        val tokens = tokenize(expression)
        val rpn = toRpn(tokens)
        return evaluateRpn(rpn)
    }

    // ---------- tokenization ----------

    private sealed interface Token {
        data class Number(val value: Double) : Token
        data class Op(val symbol: Char) : Token
        data object LParen : Token
        data object RParen : Token
    }

    private fun tokenize(expr: String): List<Token> {
        val out = mutableListOf<Token>()
        var i = 0
        while (i < expr.length) {
            val c = expr[i]
            when {
                c.isWhitespace() -> i++
                c.isDigit() || c == '.' -> {
                    val start = i
                    while (i < expr.length && (expr[i].isDigit() || expr[i] == '.')) i++
                    out += Token.Number(expr.substring(start, i).toDouble())
                }
                c.isLetter() -> {
                    val start = i
                    while (i < expr.length && expr[i].isLetter()) i++
                    val word = expr.substring(start, i).lowercase()
                    out += when (word) {
                        "pi" -> Token.Number(Math.PI)
                        "e" -> Token.Number(Math.E)
                        else -> throw IllegalArgumentException("unknown symbol: $word")
                    }
                }
                c == '(' -> { out += Token.LParen; i++ }
                c == ')' -> { out += Token.RParen; i++ }
                c in "+-*/^%" -> { out += Token.Op(c); i++ }
                else -> throw IllegalArgumentException("unexpected character: $c")
            }
        }
        return out
    }

    // ---------- shunting-yard ----------

    private fun precedence(op: Char): Int = when (op) {
        '+', '-' -> 1
        '*', '/', '%' -> 2
        '^' -> 3
        '~' -> 4 // unary minus binds tighter than * and ^
        else -> 0
    }

    private fun isRightAssociative(op: Char): Boolean = op == '^' || op == '~'

    private fun toRpn(tokens: List<Token>): List<Token> {
        val out = mutableListOf<Token>()
        val ops = ArrayDeque<Token>()
        // Track when a `-` is unary (start of expression or after an operator/lparen).
        // Unary minus uses the sentinel symbol '~' with the highest precedence (4),
        // right-associative — so `3 * -2` binds as `3 * (~2) = -6` rather than
        // `(3 * 0) - 2 = -2`.
        var prev: Token? = null
        for (raw in tokens) {
            val tok = if (raw is Token.Op && raw.symbol == '-' &&
                (prev == null || prev is Token.Op || prev is Token.LParen)
            ) Token.Op('~') else raw

            when (tok) {
                is Token.Number -> out += tok
                is Token.LParen -> ops.addLast(tok)
                is Token.RParen -> {
                    while (ops.isNotEmpty() && ops.last() !is Token.LParen) {
                        out += ops.removeLast()
                    }
                    require(ops.isNotEmpty()) { "mismatched parenthesis" }
                    ops.removeLast() // pop the LParen
                }
                is Token.Op -> {
                    while (ops.isNotEmpty()) {
                        val top = ops.last()
                        if (top !is Token.Op) break
                        val takeTop = precedence(top.symbol) > precedence(tok.symbol) ||
                            (precedence(top.symbol) == precedence(tok.symbol) && !isRightAssociative(tok.symbol))
                        if (!takeTop) break
                        out += ops.removeLast()
                    }
                    ops.addLast(tok)
                }
            }
            prev = tok
        }
        while (ops.isNotEmpty()) {
            val top = ops.removeLast()
            require(top !is Token.LParen) { "mismatched parenthesis" }
            out += top
        }
        return out
    }

    private fun evaluateRpn(rpn: List<Token>): Double {
        val stack = ArrayDeque<Double>()
        for (tok in rpn) {
            when (tok) {
                is Token.Number -> stack.addLast(tok.value)
                is Token.Op -> {
                    if (tok.symbol == '~') {
                        require(stack.isNotEmpty()) { "malformed expression" }
                        stack.addLast(-stack.removeLast())
                    } else {
                        require(stack.size >= 2) { "malformed expression" }
                        val b = stack.removeLast()
                        val a = stack.removeLast()
                        stack.addLast(
                            when (tok.symbol) {
                                '+' -> a + b
                                '-' -> a - b
                                '*' -> a * b
                                '/' -> a / b
                                '%' -> a % b
                                '^' -> a.pow(b)
                                else -> throw IllegalStateException()
                            }
                        )
                    }
                }
                else -> throw IllegalStateException()
            }
        }
        require(stack.size == 1) { "malformed expression" }
        return stack.last()
    }
}
