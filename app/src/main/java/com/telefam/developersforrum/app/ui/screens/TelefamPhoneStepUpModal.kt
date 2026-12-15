package com.telefam.developersforrum.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.composables.icons.lucide.*
import com.telefam.developersforrum.app.R
import com.telefam.developersforrum.app.ui.components.Telefam3DCircleBadge
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.AuthStep
import com.telefam.developersforrum.app.ui.viewmodel.TelefamBannerError
import com.telefam.developersforrum.app.ui.viewmodel.TelefamUiState
import com.telefam.developersforrum.app.ui.viewmodel.TelefamViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelefamPhoneStepUpModal(
    state: TelefamUiState,
    viewModel: TelefamViewModel,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var showCountrySheet by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 460.dp)
                .padding(20.dp)
                .testTag("phone_stepup_modal"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Telefam3DCircleBadge(
                        icon = Lucide.ShieldCheck,
                        contentDescription = stringResource(R.string.stepup_phone_title),
                        size = 40.dp,
                        iconSize = 18.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.stepup_phone_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Lucide.X, contentDescription = stringResource(R.string.profile_cancel))
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (state.stepUpAuthStep == AuthStep.PHONE_ENTRY) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier
                                .height(52.dp)
                                .clip(RoundedCornerShape(26.dp))
                                .clickable { showCountrySheet = true }
                                .testTag("stepup_country_button"),
                            shape = RoundedCornerShape(26.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(state.stepUpCountry.flagEmoji, fontSize = 18.sp)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = state.stepUpCountry.dialCode,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(Lucide.ChevronDown, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        }

                        OutlinedTextField(
                            value = state.stepUpPhoneInput,
                            onValueChange = viewModel::updateStepUpPhoneInput,
                            placeholder = { Text(stringResource(R.string.auth_phone_hint)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            shape = RoundedCornerShape(26.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("stepup_phone_input")
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    StepUpErrorBanner(state.stepUpError)

                    Button(
                        onClick = { viewModel.sendStepUpOtp(context) },
                        enabled = state.isStepUpPhoneValid && !state.isStepUpLoading && !state.isSensitiveActionBlocked,
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TelefamTheme.extendedColors.brandCrimson),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("stepup_send_otp_button")
                    ) {
                        if (state.isStepUpLoading) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                        } else {
                            Text(stringResource(R.string.auth_send_otp), color = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(Lucide.Send, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }
                } else {
                    Text(
                        text = state.stepUpFormattedE164,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = TelefamTheme.extendedColors.brandCrimson
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    val focusRequesters = remember { List(6) { FocusRequester() } }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                    ) {
                        state.stepUpOtpDigits.forEachIndexed { index, digit ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(
                                    1.2.dp,
                                    if (digit.isNotEmpty()) TelefamTheme.extendedColors.brandCrimson
                                    else TelefamTheme.extendedColors.cardBorder
                                ),
                                modifier = Modifier.size(width = 44.dp, height = 52.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    BasicTextField(
                                        value = digit,
                                        onValueChange = { incoming ->
                                            viewModel.updateStepUpOtpDigit(index, incoming)
                                            if (incoming.length >= 2) {
                                                focusRequesters.last().requestFocus()
                                            } else if (incoming.isNotEmpty() && index < 5) {
                                                focusRequesters[index + 1].requestFocus()
                                            }
                                        },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.titleLarge.copy(
                                            color = MaterialTheme.colorScheme.onSurface,
                                            textAlign = TextAlign.Center
                                        ),
                                        cursorBrush = SolidColor(TelefamTheme.extendedColors.brandCrimson),
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = KeyboardType.NumberPassword,
                                            imeAction = if (index == 5) ImeAction.Done else ImeAction.Next
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(focusRequesters[index])
                                            .onKeyEvent { event ->
                                                if (event.key == Key.Backspace && digit.isEmpty() && index > 0) {
                                                    focusRequesters[index - 1].requestFocus()
                                                    true
                                                } else false
                                            }
                                            .testTag("stepup_otp_box_$index")
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    StepUpErrorBanner(state.stepUpError)

                    Button(
                        onClick = viewModel::verifyStepUpOtp,
                        enabled = state.stepUpOtpDigits.all { it.length == 1 } && !state.isStepUpLoading,
                        shape = RoundedCornerShape(24.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = TelefamTheme.extendedColors.brandCrimson),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("stepup_verify_otp_button")
                    ) {
                        if (state.isStepUpLoading) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                        } else {
                            Text(stringResource(R.string.auth_verify_otp), color = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(Lucide.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    if (state.stepUpResendSecondsRemaining > 0) {
                        val mins = state.stepUpResendSecondsRemaining / 60
                        val secs = state.stepUpResendSecondsRemaining % 60
                        Text(
                            text = "${stringResource(R.string.auth_resend_in)} ${String.format("%02d:%02d", mins, secs)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TelefamTheme.extendedColors.brandCrimson
                        )
                    } else {
                        TextButton(onClick = { viewModel.sendStepUpOtp(context) }) {
                            Text(stringResource(R.string.auth_resend_now), color = TelefamTheme.extendedColors.brandCrimson)
                        }
                    }

                    TextButton(onClick = viewModel::changeStepUpPhone) {
                        Text(stringResource(R.string.auth_change_phone), color = TelefamTheme.extendedColors.brandCrimson)
                    }
                }
            }
        }
    }

    if (showCountrySheet) {
        ModalBottomSheet(
            onDismissRequest = {
                viewModel.updateStepUpCountryQuery("")
                showCountrySheet = false
            },
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp)
            ) {
                OutlinedTextField(
                    value = state.stepUpCountryQuery,
                    onValueChange = viewModel::updateStepUpCountryQuery,
                    placeholder = { Text(stringResource(R.string.auth_search_country)) },
                    leadingIcon = { Icon(Lucide.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(state.filteredStepUpCountries, key = { it.isoCode }) { country ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    viewModel.selectStepUpCountry(country)
                                    showCountrySheet = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(country.flagEmoji, fontSize = 18.sp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(country.name, modifier = Modifier.weight(1f))
                            Text(country.dialCode, color = TelefamTheme.extendedColors.brandCrimson)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepUpErrorBanner(error: TelefamBannerError) {
    if (error == TelefamBannerError.NONE) return
    val textRes = when (error) {
        TelefamBannerError.NO_INTERNET -> R.string.error_no_internet
        TelefamBannerError.INVALID_PHONE -> R.string.auth_invalid_phone
        TelefamBannerError.RATE_LIMITED -> R.string.error_rate_limited
        TelefamBannerError.GENERIC_ERROR -> R.string.error_generic
        TelefamBannerError.NONE -> return
    }
    Text(
        text = stringResource(textRes),
        color = TelefamTheme.extendedColors.brandCrimson,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(bottom = 10.dp)
    )
}
