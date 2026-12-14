package com.loreexe.spendy.data

import com.loreexe.spendy.data.local.LocalAccountEntity
import com.loreexe.spendy.data.local.LocalAutomationEntity
import com.loreexe.spendy.data.local.LocalAutomationExecutionEntity
import com.loreexe.spendy.data.local.LocalCategoryEntity
import com.loreexe.spendy.data.local.LocalInvestmentOperationEntity
import com.loreexe.spendy.data.local.LocalInvestmentPositionEntity
import com.loreexe.spendy.data.local.LocalNotificationEntity
import com.loreexe.spendy.data.local.LocalProfileEntity
import com.loreexe.spendy.data.local.LocalSavingsEntity
import com.loreexe.spendy.data.local.LocalTagEntity
import com.loreexe.spendy.data.local.LocalTransactionEntity
import com.loreexe.spendy.data.local.SpendyDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * DAO in memoria per i test unitari del repository locale: mantiene lo stato
 * tra le chiamate e permette un runner transazionale con rollback su errore.
 */
class InMemorySpendyDao(
    profile: LocalProfileEntity? = null,
    accounts: List<LocalAccountEntity> = emptyList(),
    transactions: List<LocalTransactionEntity> = emptyList(),
    categories: List<LocalCategoryEntity> = emptyList(),
    tags: List<LocalTagEntity> = emptyList(),
    savings: List<LocalSavingsEntity> = emptyList(),
    positions: List<LocalInvestmentPositionEntity> = emptyList(),
    operations: List<LocalInvestmentOperationEntity> = emptyList(),
    automations: List<LocalAutomationEntity> = emptyList(),
) : SpendyDao {
    var profileEntity: LocalProfileEntity? = profile
    val accountList = accounts.toMutableList()
    val transactionList = transactions.toMutableList()
    val categoryList = categories.toMutableList()
    val tagList = tags.toMutableList()
    val savingsList = savings.toMutableList()
    val positionList = positions.toMutableList()
    val operationList = operations.toMutableList()
    val automationList = automations.toMutableList()
    val executionList = mutableListOf<LocalAutomationExecutionEntity>()
    val notificationList = mutableListOf<LocalNotificationEntity>()

    var markAllNotificationsCalls = 0
    var markNotificationsByIdsCalls = 0
    var lastMarkedNotificationIds: List<String>? = null

    private data class Snapshot(
        val profile: LocalProfileEntity?,
        val accounts: List<LocalAccountEntity>,
        val transactions: List<LocalTransactionEntity>,
        val categories: List<LocalCategoryEntity>,
        val tags: List<LocalTagEntity>,
        val savings: List<LocalSavingsEntity>,
        val positions: List<LocalInvestmentPositionEntity>,
        val operations: List<LocalInvestmentOperationEntity>,
        val automations: List<LocalAutomationEntity>,
        val executions: List<LocalAutomationExecutionEntity>,
        val notifications: List<LocalNotificationEntity>,
    )

    private fun snapshot() = Snapshot(
        profileEntity,
        accountList.toList(),
        transactionList.toList(),
        categoryList.toList(),
        tagList.toList(),
        savingsList.toList(),
        positionList.toList(),
        operationList.toList(),
        automationList.toList(),
        executionList.toList(),
        notificationList.toList(),
    )

    private fun restore(snapshot: Snapshot) {
        profileEntity = snapshot.profile
        accountList.clear(); accountList += snapshot.accounts
        transactionList.clear(); transactionList += snapshot.transactions
        categoryList.clear(); categoryList += snapshot.categories
        tagList.clear(); tagList += snapshot.tags
        savingsList.clear(); savingsList += snapshot.savings
        positionList.clear(); positionList += snapshot.positions
        operationList.clear(); operationList += snapshot.operations
        automationList.clear(); automationList += snapshot.automations
        executionList.clear(); executionList += snapshot.executions
        notificationList.clear(); notificationList += snapshot.notifications
    }

    val transactionalRunner: suspend (suspend () -> Unit) -> Unit = { block ->
        val before = snapshot()
        try {
            block()
        } catch (error: Throwable) {
            restore(before)
            throw error
        }
    }

    override suspend fun profile(): LocalProfileEntity? = profileEntity
    override suspend fun saveProfile(profile: LocalProfileEntity) { profileEntity = profile }

    override fun observeAllAccounts(): Flow<List<LocalAccountEntity>> =
        flowOf(accountList.filter { it.deletedAt == null }.sortedBy { it.name })

    override suspend fun account(uuid: String): LocalAccountEntity? =
        accountList.firstOrNull { it.uuid == uuid }

    override fun observeAccounts(): Flow<List<LocalAccountEntity>> =
        flowOf(accountList.filter { it.archived == false && it.deletedAt == null }.sortedBy { it.name })

    override fun observeTransactions(): Flow<List<LocalTransactionEntity>> =
        flowOf(transactionList.filter { it.deletedAt == null }.sortedWith(compareByDescending<LocalTransactionEntity> { it.date }.thenBy { it.time }))

    override suspend fun lastExpenseAccountUuid(): String? =
        transactionList.filter { it.deletedAt == null }
            .asReversed()
            .firstOrNull { transaction ->
                transaction.kind == "expense" &&
                    transaction.accountUuid != null &&
                    transaction.savingsUuid == null &&
                    accountList.any {
                        it.uuid == transaction.accountUuid && !it.archived && it.deletedAt == null
                    }
            }?.accountUuid

    override fun observeCategories(): Flow<List<LocalCategoryEntity>> =
        flowOf(categoryList.filter { it.deletedAt == null }.sortedWith(compareByDescending<LocalCategoryEntity> { it.isDefault }.thenBy { it.name }))

    override fun observeTags(): Flow<List<LocalTagEntity>> =
        flowOf(tagList.filter { it.deletedAt == null }.sortedBy { it.name })

    override fun observeSavings(): Flow<List<LocalSavingsEntity>> =
        flowOf(savingsList.filter { it.deletedAt == null }.sortedBy { it.name })

    override suspend fun savingsByUuid(uuid: String): LocalSavingsEntity? =
        savingsList.firstOrNull { it.uuid == uuid }

    override fun observeInvestmentPositions(): Flow<List<LocalInvestmentPositionEntity>> =
        flowOf(positionList.filter { it.deletedAt == null }.sortedWith(compareBy<LocalInvestmentPositionEntity> { it.archived }.thenBy { it.name }))

    override fun observeInvestmentOperations(): Flow<List<LocalInvestmentOperationEntity>> =
        flowOf(operationList.filter { it.deletedAt == null }.sortedBy { it.date })

    override fun observeAutomations(): Flow<List<LocalAutomationEntity>> =
        flowOf(automationList.filter { it.deletedAt == null }.sortedWith(compareBy<LocalAutomationEntity> { it.nextRunOn }.thenBy { it.uuid }))

    override fun observeAutomationExecutions(): Flow<List<LocalAutomationExecutionEntity>> =
        flowOf(executionList.sortedWith(compareByDescending<LocalAutomationExecutionEntity> { it.scheduledDate }.thenByDescending { it.uuid }))

    override fun observeNotifications(): Flow<List<LocalNotificationEntity>> =
        flowOf(notificationList.sortedByDescending { it.createdAt })

    override fun observeTrashTransactions(): Flow<List<LocalTransactionEntity>> =
        flowOf(transactionList.filter { it.deletedAt != null }.sortedByDescending { it.deletedAt })

    override fun observeTrashAccounts(): Flow<List<LocalAccountEntity>> =
        flowOf(accountList.filter { it.deletedAt != null }.sortedByDescending { it.deletedAt })

    override fun observeTrashCategories(): Flow<List<LocalCategoryEntity>> =
        flowOf(categoryList.filter { it.deletedAt != null }.sortedByDescending { it.deletedAt })

    override fun observeTrashTags(): Flow<List<LocalTagEntity>> =
        flowOf(tagList.filter { it.deletedAt != null }.sortedByDescending { it.deletedAt })

    override fun observeTrashSavings(): Flow<List<LocalSavingsEntity>> =
        flowOf(savingsList.filter { it.deletedAt != null }.sortedByDescending { it.deletedAt })

    override fun observeTrashInvestmentPositions(): Flow<List<LocalInvestmentPositionEntity>> =
        flowOf(positionList.filter { it.deletedAt != null }.sortedByDescending { it.deletedAt })

    override fun observeTrashInvestmentOperations(): Flow<List<LocalInvestmentOperationEntity>> =
        flowOf(operationList.filter { it.deletedAt != null }.sortedByDescending { it.deletedAt })

    override fun observeTrashAutomations(): Flow<List<LocalAutomationEntity>> =
        flowOf(automationList.filter { it.deletedAt != null }.sortedByDescending { it.deletedAt })

    override suspend fun saveAccount(account: LocalAccountEntity) {
        accountList.removeAll { it.uuid == account.uuid }
        accountList += account
    }

    override suspend fun saveTransaction(transaction: LocalTransactionEntity) {
        transactionList.removeAll { it.uuid == transaction.uuid }
        transactionList += transaction
    }

    override suspend fun saveCategory(category: LocalCategoryEntity) {
        categoryList.removeAll { it.uuid == category.uuid }
        categoryList += category
    }

    override suspend fun saveTag(tag: LocalTagEntity) {
        tagList.removeAll { it.uuid == tag.uuid }
        tagList += tag
    }

    override suspend fun saveSavings(savings: LocalSavingsEntity) {
        savingsList.removeAll { it.uuid == savings.uuid }
        savingsList += savings
    }

    override suspend fun saveInvestmentPosition(position: LocalInvestmentPositionEntity) {
        positionList.removeAll { it.uuid == position.uuid }
        positionList += position
    }

    override suspend fun saveInvestmentOperation(operation: LocalInvestmentOperationEntity) {
        operationList.removeAll { it.uuid == operation.uuid }
        operationList += operation
    }

    override suspend fun saveAutomation(automation: LocalAutomationEntity) {
        automationList.removeAll { it.uuid == automation.uuid }
        automationList += automation
    }

    override suspend fun saveAutomationExecution(execution: LocalAutomationExecutionEntity) {
        executionList.removeAll { it.uuid == execution.uuid }
        executionList += execution
    }

    override suspend fun saveNotification(notification: LocalNotificationEntity) {
        notificationList.removeAll { it.uuid == notification.uuid }
        notificationList += notification
    }

    override suspend fun deleteTransaction(uuid: String) { transactionList.removeAll { it.uuid == uuid } }
    override suspend fun deleteAccount(uuid: String) { accountList.removeAll { it.uuid == uuid } }
    override suspend fun deleteCategory(uuid: String) { categoryList.removeAll { it.uuid == uuid } }
    override suspend fun deleteTag(uuid: String) { tagList.removeAll { it.uuid == uuid } }
    override suspend fun deleteSavings(uuid: String) { savingsList.removeAll { it.uuid == uuid } }
    override suspend fun deleteInvestmentOperation(uuid: String) { operationList.removeAll { it.uuid == uuid } }
    override suspend fun deleteAutomation(uuid: String) { automationList.removeAll { it.uuid == uuid } }

    override suspend fun markAllNotificationsRead(readAt: String) {
        markAllNotificationsCalls += 1
        notificationList.replaceAll { if (it.readAt == null) it.copy(readAt = readAt) else it }
    }

    override suspend fun markNotificationsRead(ids: List<String>, readAt: String) {
        markNotificationsByIdsCalls += 1
        lastMarkedNotificationIds = ids
        notificationList.replaceAll {
            if (it.uuid in ids && it.readAt == null) it.copy(readAt = readAt) else it
        }
    }

    override suspend fun softDeleteAccount(uuid: String, deletedAt: String) {
        accountList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = deletedAt) else it }
    }

    override suspend fun softDeleteTransaction(uuid: String, deletedAt: String) {
        transactionList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = deletedAt) else it }
    }

    override suspend fun softDeleteCategory(uuid: String, deletedAt: String) {
        categoryList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = deletedAt) else it }
    }

    override suspend fun softDeleteTag(uuid: String, deletedAt: String) {
        tagList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = deletedAt) else it }
    }

    override suspend fun softDeleteSavings(uuid: String, deletedAt: String) {
        savingsList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = deletedAt) else it }
    }

    override suspend fun softDeleteInvestmentPosition(uuid: String, deletedAt: String) {
        positionList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = deletedAt) else it }
    }

    override suspend fun softDeleteInvestmentOperation(uuid: String, deletedAt: String) {
        operationList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = deletedAt) else it }
    }

    override suspend fun softDeleteAutomation(uuid: String, deletedAt: String) {
        automationList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = deletedAt) else it }
    }

    override suspend fun restoreAccount(uuid: String) {
        accountList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = null) else it }
    }

    override suspend fun restoreTransaction(uuid: String) {
        transactionList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = null) else it }
    }

    override suspend fun restoreCategory(uuid: String) {
        categoryList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = null) else it }
    }

    override suspend fun restoreTag(uuid: String) {
        tagList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = null) else it }
    }

    override suspend fun restoreSavings(uuid: String) {
        savingsList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = null, closingTransactionUuid = null) else it }
    }

    override suspend fun restoreInvestmentPosition(uuid: String) {
        positionList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = null) else it }
    }

    override suspend fun restoreInvestmentOperation(uuid: String) {
        operationList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = null) else it }
    }

    override suspend fun restoreAutomation(uuid: String) {
        automationList.replaceAll { if (it.uuid == uuid) it.copy(deletedAt = null) else it }
    }

    override suspend fun deleteInvestmentPosition(uuid: String) {
        positionList.removeAll { it.uuid == uuid }
    }

    override suspend fun deleteInvestmentOperationsForPosition(uuid: String) {
        operationList.removeAll { it.positionUuid == uuid }
    }

    override suspend fun purgeDeletedTransactions() { transactionList.removeAll { it.deletedAt != null } }
    override suspend fun purgeDeletedAccounts() { accountList.removeAll { it.deletedAt != null } }
    override suspend fun purgeDeletedCategories() { categoryList.removeAll { it.deletedAt != null } }
    override suspend fun purgeDeletedTags() { tagList.removeAll { it.deletedAt != null } }
    override suspend fun purgeDeletedSavings() { savingsList.removeAll { it.deletedAt != null } }
    override suspend fun purgeDeletedInvestmentPositions() { positionList.removeAll { it.deletedAt != null } }
    override suspend fun purgeDeletedInvestmentOperations() { operationList.removeAll { it.deletedAt != null } }
    override suspend fun purgeDeletedAutomations() { automationList.removeAll { it.deletedAt != null } }

    override suspend fun clearTransactions() { transactionList.clear() }
    override suspend fun clearAccounts() { accountList.clear() }
    override suspend fun clearCategories() { categoryList.clear() }
    override suspend fun clearTags() { tagList.clear() }
    override suspend fun clearSavings() { savingsList.clear() }
    override suspend fun clearInvestmentPositions() { positionList.clear() }
    override suspend fun clearInvestmentOperations() { operationList.clear() }
    override suspend fun clearAutomations() { automationList.clear() }
    override suspend fun clearAutomationExecutions() { executionList.clear() }
    override suspend fun clearNotifications() { notificationList.clear() }

    override suspend fun accountCount(): Int = accountList.size
}
