package com.example.huetaste.domain.usecase

import com.example.huetaste.domain.repository.ReportRepository
import javax.inject.Inject

class ReportBrokenImageUseCase @Inject constructor(private val repository: ReportRepository) {
    suspend operator fun invoke(url: String) = repository.reportBrokenImage(url)
}
