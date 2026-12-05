package com.orchestrator.app.data.repository

import com.orchestrator.app.data.api.ApiService
import com.orchestrator.app.data.api.apiCall
import com.orchestrator.app.data.api.requireSuccess
import com.orchestrator.app.data.db.CategoryDao
import com.orchestrator.app.data.db.DbTransactor
import com.orchestrator.app.data.model.CategoryCreate
import com.orchestrator.app.data.model.CategoryUpdate
import com.orchestrator.app.data.model.TaskCategory
import com.orchestrator.app.data.model.toDomain
import com.orchestrator.app.data.model.toEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Task categories. Cached in Room; writes go to the server first (they are rare). */
@Singleton
class CategoryRepository @Inject constructor(
    private val api: ApiService,
    private val dao: CategoryDao,
    private val tx: DbTransactor
) {
    val categories: Flow<List<TaskCategory>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }.distinctUntilChanged()

    suspend fun refresh(): Result<Unit> = apiCall { api.getCategories() }.map { dtos ->
        tx.run {
            dao.clear()
            dao.upsert(dtos.map { it.toEntity() })
        }
    }

    suspend fun create(name: String): Result<TaskCategory> =
        apiCall { api.createCategory(CategoryCreate(name.trim())) }.map { dto ->
            dao.upsert(listOf(dto.toEntity()))
            dto.toEntity().toDomain()
        }

    suspend fun rename(id: String, name: String): Result<TaskCategory> =
        apiCall { api.updateCategory(id, CategoryUpdate(name = name.trim())) }.map { dto ->
            dao.upsert(listOf(dto.toEntity()))
            dto.toEntity().toDomain()
        }

    suspend fun setPosition(id: String, position: Int): Result<Unit> =
        apiCall { api.updateCategory(id, CategoryUpdate(position = position)) }.map { dto ->
            dao.upsert(listOf(dto.toEntity()))
        }

    /** Deletes the category on the server (the backend deletes its tasks too). */
    suspend fun delete(id: String): Result<Unit> =
        apiCall { api.deleteCategory(id).requireSuccess() }.map { dao.delete(id) }
}
