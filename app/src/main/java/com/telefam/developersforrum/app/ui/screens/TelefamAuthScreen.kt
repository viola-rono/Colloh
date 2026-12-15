package com.telefam.developersforrum.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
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
import com.composables.icons.lucide.*
import com.telefam.developersforrum.app.R
import com.telefam.developersforrum.app.ui.components.*
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.AuthStep
import com.telefam.developersforrum.app.ui.viewmodel.TelefamBannerError
import com.telefam.developersforrum.app.ui.viewmodel.TelefamUiState
import com.telefam.developersforrum.app.ui.viewmodel.TelefamViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelefamAuthScreen(
    state: TelefamUiState,
    viewModel: TelefamViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showCountrySheet by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.attemptSilentSignIn(context)
    }

    if (state.authStep == AuthStep.OTP_VERIFY) {
        BackHandler { viewModel.changePhoneNumber() }
    }

    Box(modifier = modifier.fillMaxSize()) {
        TelefamAuthWaveBackdrop(modifier = Modifier.fillMaxSize())

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            val isWide = maxWidth >= 720.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (state.isSensitiveActionBlocked) {
                    IntegrityWarningBanner(
                        modifier = Modifier
                            .widthIn(max = 520.dp)
                            .padding(bottom = 12.dp)
                    )
                }

                if (isWide) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 960.dp)
                            .padding(vertical = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(32.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AuthBrandHeader(modifier = Modifier.weight(1f))
                        Box(modifier = Modifier.weight(1f)) {
                            AuthInteractivePanel(
                                state = state,
                                viewModel = viewModel,
                                onOpenCountryPicker = { showCountrySheet = true }
                            )
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.height(12.dp))
                    AuthBrandHeader(modifier = Modifier.widthIn(max = 440.dp))
                    Spacer(modifier = Modifier.height(18.dp))
                    AuthInteractivePanel(
                        state = state,
                        viewModel = viewModel,
                        onOpenCountryPicker = { showCountrySheet = true },
                        modifier = Modifier.widthIn(max = 460.dp)
                    )
                }
                Spacer(modifier = Modifier.height(36.dp))
            }
        }
    }

    if (showCountrySheet) {
        ModalBottomSheet(
            onDismissRequest = {
                viewModel.updateCountryQuery("")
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
                    value = state.countryQuery,
                    onValueChange = viewModel::updateCountryQuery,
                    placeholder = { Text(stringResource(R.string.auth_search_country)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Lucide.Search,
                            contentDescription = stringResource(R.string.auth_search_country),
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("country_search_input")
                )
                Spacer(modifier = Modifier.height(12.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    items(state.filteredCountries, key = { it.isoCode }) { country ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    viewModel.selectCountry(country)
                                    showCountrySheet = false
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = country.flagEmoji, fontSize = 20.sp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = country.name,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = country.dialCode,
                                style = MaterialTheme.typography.titleMedium,
                                color = TelefamTheme.extendedColors.brandCrimson
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AuthBrandHeader(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        TelefamLogoEmblem(size = 82.dp, cornerRadius = 22.dp)
        Spacer(modifier = Modifier.height(12.dp))
        TelefamWordmark(fontSize = 36.sp)
        Spacer(modifier = Modifier.height(4.dp))
        TelefamTaglineRow()
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = stringResource(R.string.auth_headline),
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 24.sp
            ),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .width(44.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(TelefamTheme.extendedColors.brandCrimson)
        )
    }
}

@Composable
private fun AuthInteractivePanel(
    state: TelefamUiState,
    viewModel: TelefamViewModel,
    onOpenCountryPicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    if (state.authStep == AuthStep.PHONE_ENTRY) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .shadow(16.dp, RoundedCornerShape(24.dp), spotColor = Color.Black.copy(alpha = 0.08f)),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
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
                        icon = Lucide.Phone,
                        contentDescription = stringResource(R.string.auth_phone_title),
                        size = 44.dp,
                        iconSize = 20.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text(
                            text = stringResource(R.string.auth_phone_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.auth_phone_sub),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TelefamTheme.extendedColors.mutedText
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        modifier = Modifier
                            .height(52.dp)
                            .clip(RoundedCornerShape(26.dp))
                            .clickable(onClick = onOpenCountryPicker)
                            .testTag("country_picker_button"),
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(text = state.selectedCountry.flagEmoji, fontSize = 18.sp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = state.selectedCountry.dialCode,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Icon(
                                imageVector = Lucide.ChevronDown,
                                contentDescription = stringResource(R.string.auth_search_country),
                                tint = TelefamTheme.extendedColors.mutedText,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    OutlinedTextField(
                        value = state.phoneInput,
                        onValueChange = viewModel::updatePhoneInput,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.auth_phone_hint),
                                color = TelefamTheme.extendedColors.mutedText
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Lucide.User,
                                contentDescription = stringResource(R.string.auth_phone_hint),
                                tint = TelefamTheme.extendedColors.mutedText,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Phone,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { viewModel.sendOtp(context) }),
                        shape = RoundedCornerShape(26.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = TelefamTheme.extendedColors.brandCrimson,
                            unfocusedBorderColor = TelefamTheme.extendedColors.cardBorder,
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("phone_input")
                    )
                }

                BannerFeedback(state.bannerError)

                Spacer(modifier = Modifier.height(16.dp))

                CrimsonPrimaryButton(
                    text = stringResource(R.string.auth_send_otp),
                    icon = Lucide.Send,
                    isLoading = state.isLoading,
                    enabled = state.isPhoneFormatValid && !state.isLoading && !state.isSensitiveActionBlocked,
                    onClick = { viewModel.sendOtp(context) },
                    modifier = Modifier.testTag("send_otp_button")
                )

                Spacer(modifier = Modifier.height(14.dp))
                OrDivider()
                Spacer(modifier = Modifier.height(14.dp))

                OutlinedButton(
                    onClick = { viewModel.signInWithGoogle(context) },
                    enabled = !state.isLoading && !state.isSensitiveActionBlocked,
                    shape = RoundedCornerShape(28.dp),
                    border = BorderStroke(1.2.dp, TelefamTheme.extendedColors.brandCrimson),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("google_signin_button")
                ) {
                    GoogleGMark(size = 20.dp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.auth_google),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    } else {
        OtpVerifyContent(state = state, viewModel = viewModel, modifier = modifier)
    }
}

@Composable
private fun OtpVerifyContent(
    state: TelefamUiState,
    viewModel: TelefamViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focusRequesters = remember { List(6) { FocusRequester() } }
    val allFilled = state.otpDigits.all { it.length == 1 }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.auth_otp_sent),
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = state.formattedE164,
            style = MaterialTheme.typography.headlineSmall,
            color = TelefamTheme.extendedColors.brandCrimson
        )
        Spacer(modifier = Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            state.otpDigits.forEachIndexed { index, digit ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(
                        1.4.dp,
                        if (digit.isNotEmpty()) TelefamTheme.extendedColors.brandCrimson
                        else TelefamTheme.extendedColors.cardBorder
                    ),
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .size(width = 48.dp, height = 56.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        BasicTextField(
                            value = digit,
                            onValueChange = { incoming ->
                                viewModel.updateOtpDigit(index, incoming)
                                if (incoming.length >= 2) {
                                    focusRequesters.last().requestFocus()
                                } else if (incoming.isNotEmpty() && index < 5) {
                                    focusRequesters[index + 1].requestFocus()
                                }
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.headlineSmall.copy(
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
                                .testTag("otp_box_$index")
                        )
                    }
                }
            }
        }

        BannerFeedback(state.bannerError)

        Spacer(modifier = Modifier.height(20.dp))

        CrimsonPrimaryButton(
            text = stringResource(R.string.auth_verify_otp),
            icon = Lucide.Check,
            isLoading = state.isLoading,
            enabled = allFilled && !state.isLoading && !state.isSensitiveActionBlocked,
            onClick = viewModel::verifyOtp,
            modifier = Modifier.testTag("verify_otp_button")
        )

        Spacer(modifier = Modifier.height(16.dp))

        if (state.resendSecondsRemaining > 0) {
            val mins = state.resendSecondsRemaining / 60
            val secs = state.resendSecondsRemaining % 60
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${stringResource(R.string.auth_resend_in)} ",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = String.format("%02d:%02d", mins, secs),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = TelefamTheme.extendedColors.brandCrimson
                )
            }
        } else {
            TextButton(
                onClick = { viewModel.sendOtp(context) },
                enabled = !state.isLoading && !state.isSensitiveActionBlocked,
                modifier = Modifier.testTag("resend_otp_button")
            ) {
                Text(
                    text = stringResource(R.string.auth_resend_now),
                    color = TelefamTheme.extendedColors.brandCrimson,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        OrDivider()
        Spacer(modifier = Modifier.height(10.dp))

        TextButton(
            onClick = viewModel::changePhoneNumber,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("change_phone_button")
        ) {
            Icon(
                imageVector = Lucide.RefreshCw,
                contentDescription = stringResource(R.string.auth_change_phone),
                tint = TelefamTheme.extendedColors.brandCrimson,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.auth_change_phone),
                style = MaterialTheme.typography.labelLarge,
                color = TelefamTheme.extendedColors.brandCrimson
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Telefam3DCircleBadge(
                icon = Lucide.ShieldCheck,
                contentDescription = stringResource(R.string.auth_privacy_note),
                size = 38.dp,
                iconSize = 18.dp
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.auth_privacy_note),
                style = MaterialTheme.typography.bodyMedium,
                color = TelefamTheme.extendedColors.mutedText
            )
        }
    }
}

@Composable
private fun CrimsonPrimaryButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isLoading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val crimson = TelefamTheme.extendedColors.brandCrimson
    val deep = TelefamTheme.extendedColors.brandCrimsonDeep
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(28.dp),
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            disabledContainerColor = crimson.copy(alpha = 0.4f),
            contentColor = Color.White,
            disabledContentColor = Color.White.copy(alpha = 0.8f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(54.dp)
            .shadow(if (enabled) 10.dp else 0.dp, RoundedCornerShape(28.dp), spotColor = crimson.copy(alpha = 0.45f))
            .background(
                brush = if (enabled) Brush.horizontalGradient(listOf(crimson, deep))
                else Brush.horizontalGradient(listOf(crimson.copy(alpha = 0.45f), deep.copy(alpha = 0.45f))),
                shape = RoundedCornerShape(28.dp)
            )
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(22.dp)
            )
        } else {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 16.sp),
                color = Color.White
            )
            Spacer(modifier = Modifier.width(8.dp))
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun OrDivider() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        HorizontalDivider(modifier = Modifier.weight(1f), color = TelefamTheme.extendedColors.cardBorder)
        Text(
            text = stringResource(R.string.auth_or),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = TelefamTheme.extendedColors.mutedText,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
        HorizontalDivider(modifier = Modifier.weight(1f), color = TelefamTheme.extendedColors.cardBorder)
    }
}

@Composable
private fun BannerFeedback(error: TelefamBannerError) {
    if (error == TelefamBannerError.NONE) return
    val textRes = when (error) {
        TelefamBannerError.NO_INTERNET -> R.string.error_no_internet
        TelefamBannerError.INVALID_PHONE -> R.string.auth_invalid_phone
        TelefamBannerError.RATE_LIMITED -> R.string.error_rate_limited
        TelefamBannerError.GENERIC_ERROR -> R.string.error_generic
        TelefamBannerError.NONE -> return
    }
    Spacer(modifier = Modifier.height(10.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(TelefamTheme.extendedColors.brandTint)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("error_banner"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (error == TelefamBannerError.NO_INTERNET) Lucide.WifiOff else Lucide.ShieldAlert,
            contentDescription = stringResource(textRes),
            tint = TelefamTheme.extendedColors.brandCrimson,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = stringResource(textRes),
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = TelefamTheme.extendedColors.brandCrimson
        )
    }
}

@Composable
fun IntegrityWarningBanner(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("integrity_warning_banner"),
        shape = RoundedCornerShape(14.dp),
        color = TelefamTheme.extendedColors.warningBanner.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, TelefamTheme.extendedColors.warningBanner)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Lucide.ShieldAlert,
                contentDescription = stringResource(R.string.integrity_warning),
                tint = TelefamTheme.extendedColors.warningBanner,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.integrity_warning),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}
