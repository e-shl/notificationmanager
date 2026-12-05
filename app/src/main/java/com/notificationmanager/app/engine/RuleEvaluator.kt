package com.notificationmanager.app.engine

import android.content.Context
import com.notificationmanager.app.R
import com.notificationmanager.app.model.CombineMode
import com.notificationmanager.app.model.PreviewVerdict
import com.notificationmanager.app.model.RegexPreviewResult
import com.notificationmanager.app.model.RegexRule
import com.notificationmanager.app.model.RuleAction

sealed class RuleMatchOutcome {
    data class AllowedByWhite(val rule: RegexRule, val groupNumber: Int, val token: String) : RuleMatchOutcome()
    data class BlockedByRule(val rule: RegexRule, val groupNumber: Int, val token: String) : RuleMatchOutcome()
    data object NoMatch : RuleMatchOutcome()
}

object RuleEvaluator {

    fun matchAgainstRules(
        rules: List<RegexRule>,
        packageName: String,
        title: String,
        text: String,
        channelId: String = "",
        notifKey: String = "",
        category: String = ""
    ): RuleMatchOutcome {
        val fullText = "$title $text".trim()
        var dismissIndex = 0
        var snoozeIndex = 0

        for (rule in rules) {
            val groupNum = if (rule.action == RuleAction.DISMISS) ++dismissIndex else ++snoozeIndex
            if (!rule.enabled) continue
            if (rule.packageName != "*" && packageName != "*" && rule.packageName != packageName) continue

            if (rule.whiteListRegex.isNotBlank()) {
                val whiteMatch = runCatching {
                    Regex(rule.whiteListRegex, RegexOption.IGNORE_CASE).find(fullText)
                }.getOrNull()
                if (whiteMatch != null) {
                    return RuleMatchOutcome.AllowedByWhite(rule, groupNum, whiteMatch.value)
                }
            }

            val blockedToken = rule.findBlockedMatch(title, text, channelId, notifKey, category)
            if (blockedToken != null) {
                return RuleMatchOutcome.BlockedByRule(rule, groupNum, blockedToken)
            }
        }
        return RuleMatchOutcome.NoMatch
    }

    fun evaluatePreview(
        context: Context,
        rules: List<RegexRule>,
        sampleTitle: String,
        sampleText: String,
        targetPackage: String,
        draftWhiteRegex: String,
        draftUseSingleField: Boolean,
        draftBlackRegex: String,
        draftTitleRegex: String,
        draftTextRegex: String,
        draftCombineMode: CombineMode,
        sampleChannelId: String = "",
        draftChannelRegex: String = "",
        sampleKey: String = "",
        draftKeyRegex: String = "",
        sampleCategory: String = "",
        draftCategoryRegex: String = ""
    ): RegexPreviewResult {
        val cleanTitle = sampleTitle.trim()
        val cleanText = sampleText.trim()
        val cleanChannel = sampleChannelId.trim()
        val cleanKey = sampleKey.trim()
        val cleanCategory = sampleCategory.trim()
        val combined = "$cleanTitle $cleanText".trim()
        val pkg = targetPackage.trim().ifEmpty { "*" }
        if (combined.isEmpty() && cleanChannel.isEmpty() && draftChannelRegex.isBlank() && cleanKey.isEmpty() && draftKeyRegex.isBlank() && cleanCategory.isEmpty() && draftCategoryRegex.isBlank()) {
            return RegexPreviewResult(
                verdict = PreviewVerdict.PASSED_NO_MATCH,
                matchedRuleIndex = null,
                matchedToken = null,
                description = context.getString(R.string.preview_empty)
            )
        }

        if (draftWhiteRegex.isNotBlank()) {
            val whiteMatch = runCatching {
                Regex(draftWhiteRegex, RegexOption.IGNORE_CASE).find(combined)
            }.getOrNull()
            if (whiteMatch != null) {
                return RegexPreviewResult(
                    verdict = PreviewVerdict.ALLOWED_BY_DRAFT_WHITE,
                    matchedRuleIndex = null,
                    matchedToken = whiteMatch.value,
                    description = context.getString(R.string.preview_allowed_draft, whiteMatch.value)
                )
            }
        }

        val draftRule = RegexRule(
            id = "draft",
            packageName = pkg,
            whiteListRegex = draftWhiteRegex,
            blackListRegex = draftBlackRegex,
            useSingleField = draftUseSingleField,
            titleRegex = draftTitleRegex,
            textRegex = draftTextRegex,
            combineMode = draftCombineMode,
            channelIdRegex = draftChannelRegex,
            keyRegex = draftKeyRegex,
            categoryRegex = draftCategoryRegex
        )
        val draftToken = draftRule.findBlockedMatch(cleanTitle, cleanText, cleanChannel, cleanKey, cleanCategory)
        if (draftToken != null) {
            return RegexPreviewResult(
                verdict = PreviewVerdict.DELETED_BY_DRAFT,
                matchedRuleIndex = null,
                matchedToken = draftToken,
                description = context.getString(R.string.preview_deleted_draft, draftToken)
            )
        }

        return when (val outcome = matchAgainstRules(rules, pkg, cleanTitle, cleanText, cleanChannel, cleanKey, cleanCategory)) {
            is RuleMatchOutcome.AllowedByWhite -> RegexPreviewResult(
                verdict = PreviewVerdict.ALLOWED_BY_RULE_WHITE,
                matchedRuleIndex = outcome.groupNumber,
                matchedToken = outcome.token,
                description = context.getString(R.string.preview_allowed_rule, outcome.groupNumber, outcome.token)
            )
            is RuleMatchOutcome.BlockedByRule -> RegexPreviewResult(
                verdict = PreviewVerdict.DELETED_BY_RULE,
                matchedRuleIndex = outcome.groupNumber,
                matchedToken = outcome.token,
                description = context.getString(R.string.preview_deleted_rule, outcome.groupNumber, outcome.token)
            )
            RuleMatchOutcome.NoMatch -> RegexPreviewResult(
                verdict = PreviewVerdict.PASSED_NO_MATCH,
                matchedRuleIndex = null,
                matchedToken = null,
                description = context.getString(R.string.preview_no_match)
            )
        }
    }
}
