package com.example.ui

sealed interface BackupOperationStatus {
    data object Idle : BackupOperationStatus
    data class InProgress(val message: String) : BackupOperationStatus
    data class Success(val message: String) : BackupOperationStatus
    data class Error(val message: String) : BackupOperationStatus
}
