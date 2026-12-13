package ru.course.cityservices.domain

enum class InputField { USERNAME, PASSWORD, COMMENT, ADDRESS }

sealed interface FieldIssue {
    data class Missing(val field: InputField) : FieldIssue
    data class TooShort(val field: InputField, val minimum: Int) : FieldIssue
}

object RequestValidator {
    const val MIN_COMMENT_LENGTH = 10

    fun validate(comment: String, address: String): List<FieldIssue> = buildList {
        if (comment.isBlank()) add(FieldIssue.Missing(InputField.COMMENT))
        else if (comment.length < MIN_COMMENT_LENGTH) {
            add(FieldIssue.TooShort(InputField.COMMENT, MIN_COMMENT_LENGTH))
        }
        if (address.isBlank()) add(FieldIssue.Missing(InputField.ADDRESS))
    }
}
