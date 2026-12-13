package ru.course.cityservices.network

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class FakeServerSnapshot(
    val version: Int = 1,
    val nextRequestId: Long,
    val requests: List<RequestDto>,
) {
    fun isValid(): Boolean = version == 1 && nextRequestId > 0 &&
        requests.all { it.id > 0 && it.userId > 0 && it.serviceId > 0 } &&
        requests.map { it.id }.distinct().size == requests.size &&
        nextRequestId > (requests.maxOfOrNull { it.id } ?: 0)
}

interface FakeServerStore {
    suspend fun load(): ApiResult<FakeServerSnapshot?>
    suspend fun save(snapshot: FakeServerSnapshot): ApiResult<Unit>
}

/** Server state is separate from the client's Room database. No Android dependency. */
class FileFakeServerStore(
    private val file: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : FakeServerStore {
    override suspend fun load(): ApiResult<FakeServerSnapshot?> = withContext(dispatcher) {
        if (!file.exists()) return@withContext ApiResult.Success(null)
        try {
            val snapshot = DataInputStream(file.inputStream().buffered()).use { input ->
                require(input.readInt() == 0x43535631)
                val version = input.readInt()
                val next = input.readLong()
                val count = input.readInt().also { require(it in 0..100_000) }
                val rows = List(count) {
                    RequestDto(input.readLong(), input.readLong(), input.readLong(),
                        input.readString(), input.readString(), input.readString(), input.readLong())
                }
                require(input.read() == -1)
                FakeServerSnapshot(version, next, rows)
            }
            if (snapshot.isValid()) ApiResult.Success(snapshot)
            else ApiResult.Failure(ApiFailureCode.INVALID_RESPONSE)
        } catch (_: IllegalArgumentException) {
            ApiResult.Failure(ApiFailureCode.INVALID_RESPONSE)
        } catch (_: IOException) {
            ApiResult.Failure(ApiFailureCode.UNAVAILABLE)
        }
    }

    override suspend fun save(snapshot: FakeServerSnapshot): ApiResult<Unit> = withContext(dispatcher) {
        if (!snapshot.isValid()) return@withContext ApiResult.Failure(ApiFailureCode.INVALID_RESPONSE)
        val temp = File(file.parentFile, "${file.name}.tmp")
        try {
            if (file.parentFile?.let { it.exists() || it.mkdirs() } == false) throw IOException("Cannot create snapshot directory")
            FileOutputStream(temp).use { stream ->
                val out = DataOutputStream(stream)
                out.writeInt(0x43535631)
                out.writeInt(snapshot.version)
                out.writeLong(snapshot.nextRequestId)
                out.writeInt(snapshot.requests.size)
                snapshot.requests.forEach { row ->
                    out.writeLong(row.id); out.writeLong(row.userId); out.writeLong(row.serviceId)
                    out.writeString(row.status); out.writeString(row.comment); out.writeString(row.address)
                    out.writeLong(row.createdAtEpochMillis)
                }
                out.flush()
                stream.fd.sync()
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING)
            ApiResult.Success(Unit)
        } catch (_: IOException) {
            ApiResult.Failure(ApiFailureCode.UNAVAILABLE)
        } finally {
            temp.delete()
        }
    }

    private fun DataInputStream.readString(): String {
        val size = readInt().also { require(it in 0..16_777_216) }
        return ByteArray(size).also { readFully(it) }.toString(Charsets.UTF_8)
    }

    private fun DataOutputStream.writeString(value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        writeInt(bytes.size)
        write(bytes)
    }
}
