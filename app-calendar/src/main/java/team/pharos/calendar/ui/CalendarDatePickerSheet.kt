package team.pharos.calendar.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import team.pharos.calendar.R
import team.pharos.design.theme.PharosTheme
import team.pharos.design.tokens.PharosCornerRadius
import team.pharos.design.tokens.PharosSpacing

private data class QuickJumpOption(
    val labelResId: Int,
    val targetDate: LocalDate
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CalendarDatePickerSheetContent(
    initialDate: LocalDate,
    onSelectDate: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val today = remember { LocalDate.now() }
    val quickJumpOptions = remember(today) {
        listOf(
            QuickJumpOption(R.string.date_picker_jump_today, today),
            QuickJumpOption(R.string.date_picker_jump_next_week, today.plusWeeks(1)),
            QuickJumpOption(R.string.date_picker_jump_next_month, today.plusMonths(1)),
            QuickJumpOption(R.string.date_picker_jump_next_year, today.plusYears(1))
        )
    }

    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = initialDate.toUtcEpochMillis()
    )

    LaunchedEffect(initialDate) {
        val millis = initialDate.toUtcEpochMillis()
        datePickerState.selectedDateMillis = millis
        datePickerState.displayedMonthMillis = millis
    }

    val selectedDate = datePickerState.selectedDateMillis?.toUtcLocalDate()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = PharosSpacing.md)
    ) {
        Text(
            text = stringResource(R.string.date_picker_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(horizontal = PharosSpacing.screenHorizontal)
                .padding(bottom = PharosSpacing.sm)
                .semantics { heading() }
        )

        QuickJumpChipRow(
            options = quickJumpOptions,
            selectedDate = selectedDate,
            onJump = { target ->
                val targetMillis = target.toUtcEpochMillis()
                datePickerState.selectedDateMillis = targetMillis
                datePickerState.displayedMonthMillis = targetMillis
                onSelectDate(target)
            }
        )

        DatePicker(
            state = datePickerState,
            title = null,
            showModeToggle = true,
            colors = DatePickerDefaults.colors(
                containerColor = Color.Transparent
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = PharosSpacing.screenHorizontal, vertical = PharosSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.date_picker_cancel),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Button(
                onClick = {
                    val chosenDate = datePickerState.selectedDateMillis?.toUtcLocalDate() ?: initialDate
                    onSelectDate(chosenDate)
                },
                shape = RoundedCornerShape(PharosCornerRadius.control),
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.date_picker_confirm),
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun QuickJumpChipRow(
    options: List<QuickJumpOption>,
    selectedDate: LocalDate?,
    onJump: (LocalDate) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = PharosSpacing.screenHorizontal)
            .padding(bottom = PharosSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(PharosSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { option ->
            val isSelected = selectedDate == option.targetDate
            FilterChip(
                selected = isSelected,
                onClick = { onJump(option.targetDate) },
                modifier = Modifier.heightIn(min = PharosSpacing.minTouchTarget),
                label = {
                    Text(
                        text = stringResource(option.labelResId),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        ),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                shape = RoundedCornerShape(PharosCornerRadius.chip),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = isSelected,
                    borderColor = PharosTheme.colors.hairline,
                    selectedBorderColor = Color.Transparent,
                    borderWidth = 1.dp
                ),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = PharosTheme.colors.surfaceSubtle,
                    labelColor = MaterialTheme.colorScheme.onSurface,
                    selectedContainerColor = PharosTheme.colors.accentSoft,
                    selectedLabelColor = PharosTheme.colors.accentInk
                )
            )
        }
    }
}

private fun LocalDate.toUtcEpochMillis(): Long =
    atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.toUtcLocalDate(): LocalDate =
    Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()
