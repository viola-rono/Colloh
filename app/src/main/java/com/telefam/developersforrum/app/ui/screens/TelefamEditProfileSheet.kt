package com.telefam.developersforrum.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.*
import com.telefam.developersforrum.app.R
import com.telefam.developersforrum.app.core.CountryOption
import com.telefam.developersforrum.app.core.NativeCoreEngine
import com.telefam.developersforrum.app.ui.theme.TelefamTheme
import com.telefam.developersforrum.app.ui.viewmodel.TelefamBannerError
import com.telefam.developersforrum.app.ui.viewmodel.TelefamUiState
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TelefamEditProfileSheet(
    state: TelefamUiState,
    onDismiss: () -> Unit,
    onSave: (
        displayName: String,
        username: String,
        bio: String,
        dateOfBirth: String?,
        gender: String?,
        countryIso: String?
    ) -> Unit,
    onOpenVerifyPhone: () -> Unit
) {
    val session = state.session
    var displayName by remember(session?.userId) { mutableStateOf(session?.displayName ?: "Telefam User") }
    var username by remember(session?.userId) { mutableStateOf(session?.username ?: "tele283838") }
    var bio by remember(session?.userId) { mutableStateOf(session?.bio.orEmpty()) }
    var dob by remember(session?.userId) { mutableStateOf(session?.dateOfBirth.orEmpty()) }
    var gender by remember(session?.userId) { mutableStateOf(session?.gender) }
    var selectedCountry by remember(session?.userId) {
        mutableStateOf(NativeCoreEngine.countryByIso(session?.countryIso ?: state.selectedCountry.isoCode))
    }

    var showDatePicker by remember { mutableStateOf(false) }
    var showCountryDialog by remember { mutableStateOf(false) }
    var countryQuery by remember { mutableStateOf("") }

    val cleanName = NativeCoreEngine.sanitizeProfileText(displayName, 50, allowEmpty = false)
    val cleanUsername = NativeCoreEngine.sanitizeUsername(username)
    val dobValid = dob.isBlank() || NativeCoreEngine.validateDobAge13Plus(dob)
    val canSave = cleanName != null && cleanUsername != null && dobValid && !state.isSavingProfile

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.profile_edit_profile),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(Lucide.X, contentDescription = stringResource(R.string.profile_cancel))
                }
            }

            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it.take(50) },
                label = { Text(stringResource(R.string.profile_name_label)) },
                isError = cleanName == null,
                supportingText = if (cleanName == null) {
                    { Text(stringResource(R.string.profile_name_error)) }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_name_input")
            )

            OutlinedTextField(
                value = username,
                onValueChange = { username = it.take(25) },
                label = { Text(stringResource(R.string.profile_username_label)) },
                prefix = { Text("@") },
                isError = cleanUsername == null,
                supportingText = if (cleanUsername == null) {
                    { Text(stringResource(R.string.profile_username_error)) }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_username_input")
            )

            OutlinedTextField(
                value = bio,
                onValueChange = { bio = it.take(160) },
                label = { Text(stringResource(R.string.profile_bio_label)) },
                minLines = 2,
                maxLines = 4,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("edit_bio_input")
            )

            // Date of Birth (Strictly >= 13)
            OutlinedTextField(
                value = dob,
                onValueChange = {},
                readOnly = true,
                label = { Text(stringResource(R.string.profile_dob_label)) },
                trailingIcon = {
                    IconButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("edit_dob_picker_button")
                    ) {
                        Icon(Lucide.Calendar, contentDescription = stringResource(R.string.profile_dob_label))
                    }
                },
                isError = !dobValid,
                supportingText = if (!dobValid) {
                    { Text(stringResource(R.string.profile_age_error)) }
                } else null,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showDatePicker = true }
                    .testTag("edit_dob_input")
            )

            // Gender chips
            Text(
                text = stringResource(R.string.profile_gender_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            val genderOptions = listOf("Female", "Male", "Non-binary", "Prefer not to say")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                genderOptions.forEach { option ->
                    val selected = gender == option
                    FilterChip(
                        selected = selected,
                        onClick = { gender = if (selected) null else option },
                        label = { Text(option) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TelefamTheme.extendedColors.brandCrimson,
                            selectedLabelColor = Color.White
                        ),
                        modifier = Modifier.testTag("gender_chip_${option.lowercase().replace(" ", "_")}")
                    )
                }
            }

            // Country row (autofilled from device signal for Google users, editable)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { showCountryDialog = true }
                    .testTag("edit_country_selector")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(selectedCountry.flagEmoji, fontSize = 20.sp)
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = selectedCountry.name,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        imageVector = Lucide.ChevronDown,
                        contentDescription = null,
                        tint = TelefamTheme.extendedColors.mutedText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Phone change / verification redirect
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, TelefamTheme.extendedColors.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Lucide.Phone,
                        contentDescription = stringResource(R.string.profile_phone_label),
                        tint = TelefamTheme.extendedColors.brandCrimson,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = session?.phoneMasked?.takeIf { it.isNotBlank() } ?: stringResource(R.string.profile_phone_label),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onOpenVerifyPhone,
                        modifier = Modifier.testTag("edit_change_phone_button")
                    ) {
                        Text(
                            text = if (session?.phoneVerified == true) stringResource(R.string.profile_change_or_verify)
                            else stringResource(R.string.profile_change_or_verify),
                            color = TelefamTheme.extendedColors.brandCrimson,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            if (state.profileBannerError != TelefamBannerError.NONE) {
                Text(
                    text = stringResource(
                        if (state.profileBannerError == TelefamBannerError.NO_INTERNET) R.string.error_no_internet
                        else R.string.error_generic
                    ),
                    color = TelefamTheme.extendedColors.brandCrimson,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Button(
                onClick = {
                    onSave(
                        cleanName ?: displayName,
                        cleanUsername ?: username,
                        bio,
                        dob.takeIf { it.isNotBlank() },
                        gender,
                        selectedCountry.isoCode
                    )
                },
                enabled = canSave,
                shape = RoundedCornerShape(24.dp),
                colors = ButtonDefaults.buttonColors(containerColor = TelefamTheme.extendedColors.brandCrimson),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("save_profile_button")
            ) {
                if (state.isSavingProfile) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Icon(Lucide.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.profile_save), color = Color.White)
                }
            }
        }
    }

    if (showDatePicker) {
        val maxCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            add(Calendar.YEAR, -13)
        }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = maxCal.timeInMillis,
            yearRange = 1920..maxCal.get(Calendar.YEAR)
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { millis ->
                            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                                timeZone = TimeZone.getTimeZone("UTC")
                            }
                            dob = fmt.format(Date(millis))
                        }
                        showDatePicker = false
                    }
                ) {
                    Text(stringResource(R.string.profile_save), color = TelefamTheme.extendedColors.brandCrimson)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.profile_cancel))
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showCountryDialog) {
        ModalBottomSheet(
            onDismissRequest = {
                countryQuery = ""
                showCountryDialog = false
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
                    value = countryQuery,
                    onValueChange = { countryQuery = it },
                    placeholder = { Text(stringResource(R.string.auth_search_country)) },
                    leadingIcon = { Icon(Lucide.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(NativeCoreEngine.searchCountries(countryQuery), key = { it.isoCode }) { country: CountryOption ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    selectedCountry = country
                                    countryQuery = ""
                                    showCountryDialog = false
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(country.flagEmoji, fontSize = 18.sp)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(country.name, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}
