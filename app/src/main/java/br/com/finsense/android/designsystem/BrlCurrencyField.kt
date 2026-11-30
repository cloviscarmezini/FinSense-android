package br.com.finsense.android.designsystem

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign

@Composable
fun BrlCurrencyTextField(
    valueText: String,
    onValueChange: (String) -> Unit,
    label: String = "Valor",
    placeholder: String = "R$ 0,00",
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = TextFieldValue(text = valueText, selection = TextRange(valueText.length)),
        onValueChange = { incoming ->
            val formatted = AppFormatters.formatCurrencyMaskedInput(incoming.text)
            onValueChange(formatted)
        },
        label = { Text(label) },
        placeholder = { Text(placeholder, color = LiquidColors.textSecondary.copy(alpha = 0.6f)) },
        singleLine = true,
        textStyle = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            color = LiquidColors.textPrimary
        ),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = LiquidColors.primaryBlue,
            unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
            focusedLabelColor = LiquidColors.primaryBlue,
            unfocusedLabelColor = LiquidColors.textSecondary,
            focusedTextColor = LiquidColors.textPrimary,
            unfocusedTextColor = LiquidColors.textPrimary
        ),
        modifier = modifier
    )
}
