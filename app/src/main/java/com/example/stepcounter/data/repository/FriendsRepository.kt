package com.example.stepcounter.data.repository

import android.util.Log
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import com.example.stepcounter.cat.CatBreed
import com.example.stepcounter.cat.CatMood
import com.example.stepcounter.cat.CatMoods
import com.example.stepcounter.cat.CatProfile
import java.util.Calendar
import java.util.UUID
import kotlin.coroutines.resume

/** One competitor on the live leaderboard. */
data class FriendProfile(
    val id: String,
    val name: String,
    val code: String,
    val steps: Int,
    val goal: Int,
    val lastUpdated: Long,
    val isMe: Boolean = false,
    /** The member's adopted cat, if any. Null for members who haven't adopted one (or old app versions). */
    val catBreed: CatBreed? = null,
    val catName: String? = null,
    val catMood: CatMood = CatMood.ASLEEP
)

sealed class AddFriendResult {
    data class Success(val name: String) : AddFriendResult()
    object NotFound : AddFriendResult()
    object Self : AddFriendResult()
    object AlreadyFriend : AddFriendResult()
    data class Error(val message: String) : AddFriendResult()
}

/**
 * A group whose members all share a single leaderboard. Unlike friends (which are
 * pairwise), a group is one shared roster: adding someone once makes them visible to
 * every other member, so members never have to add each other individually.
 */
data class StepGroup(
    val id: String,
    val name: String,
    val code: String,
    val createdBy: String,
    val memberIds: Set<String>
) {
    fun isCreator(userId: String): Boolean = createdBy == userId
}

sealed class GroupResult {
    data class Created(val group: StepGroup) : GroupResult()
    data class Joined(val name: String) : GroupResult()
    data class MemberAdded(val name: String) : GroupResult()
    data class Deleted(val name: String) : GroupResult()
    data class Left(val name: String) : GroupResult()
    object NotFound : GroupResult()
    object AlreadyMember : GroupResult()
    object NotAllowed : GroupResult()
    data class Error(val message: String) : GroupResult()
}

/**
 * Minimal real-time backend on top of Firebase Realtime Database.
 *
 * Schema:
 *   /users/{userId} = { name, code, steps, goal, lastUpdated, catBreed?, catName?, catMood?,
 *                       friends/{friendId}: true }
 *   /codes/{CODE}   = userId   (lookup table so friends can be added by a short code)
 *
 * No auth is used — each device owns a locally-generated userId. Secure the DB with
 * test-mode rules for the demo (see setup notes).
 */
class FriendsRepository {

    // Throws (and we fall back to offline mode) when google-services.json is a placeholder
    // or Firebase isn't initialized. The Realtime Database URL is bound explicitly so the
    // app connects regardless of whether google-services.json carries a firebase_url.
    private val db: DatabaseReference? = try {
        FirebaseDatabase.getInstance(DATABASE_URL).reference
    } catch (e: Throwable) {
        Log.w(TAG, "Firebase not configured; friends will stay offline", e)
        null
    }

    val isAvailable: Boolean get() = db != null

    /** Push my latest profile + today's steps so friends see me live. */
    suspend fun publishProfile(
        id: String,
        name: String,
        code: String,
        steps: Int,
        goal: Int,
        cat: CatProfile? = null,
        catMood: CatMood? = null
    ) {
        val root = db ?: return
        val updates = hashMapOf<String, Any>(
            "/users/$id/name" to name,
            "/users/$id/code" to code,
            "/users/$id/steps" to steps,
            "/users/$id/goal" to goal,
            "/users/$id/lastUpdated" to System.currentTimeMillis(),
            "/codes/$code" to id
        )
        // Only written once a cat is adopted, so callers without cat info never clear it.
        if (cat != null) {
            updates["/users/$id/catBreed"] = cat.breed.name
            updates["/users/$id/catName"] = cat.name
            if (catMood != null) updates["/users/$id/catMood"] = catMood.name
        }
        try {
            root.updateChildrenAwait(updates)
        } catch (e: Exception) {
            Log.w(TAG, "publishProfile failed", e)
        }
    }

    /** Add a friend by their share code. The link is mutual. */
    suspend fun addFriendByCode(myId: String, rawCode: String): AddFriendResult {
        val root = db ?: return AddFriendResult.Error("Not connected")
        val code = rawCode.trim().uppercase()
        if (code.isEmpty()) return AddFriendResult.NotFound

        return try {
            val friendId = root.child("codes").child(code).readOnce()
                .getValue(String::class.java)
                ?: return AddFriendResult.NotFound

            if (friendId == myId) return AddFriendResult.Self

            val existing = root.child("users").child(myId).child("friends").child(friendId)
                .readOnce().getValue(Boolean::class.java)
            if (existing == true) return AddFriendResult.AlreadyFriend

            val friendName = root.child("users").child(friendId).child("name")
                .readOnce().getValue(String::class.java) ?: "Friend"

            root.updateChildrenAwait(
                hashMapOf(
                    "/users/$myId/friends/$friendId" to true,
                    "/users/$friendId/friends/$myId" to true
                )
            )
            AddFriendResult.Success(friendName)
        } catch (e: Exception) {
            Log.w(TAG, "addFriendByCode failed", e)
            AddFriendResult.Error(e.message ?: "Unknown error")
        }
    }

    /**
     * Live leaderboard: me + my friends, newest step counts streamed in real time.
     * Emits an empty list when Firebase isn't configured.
     */
    fun observeLeaderboard(myId: String): Flow<List<FriendProfile>> {
        val root = db ?: return flowOf(emptyList())
        return combine(
            observeFriendIds(root, myId),
            observeAllUsers(root)
        ) { friendIds, allUsers ->
            val visible = friendIds + myId
            allUsers
                .filter { it.id in visible }
                .map { if (it.id == myId) it.copy(isMe = true) else it }
                .sortedByDescending { it.steps }
        }
    }

    private fun observeFriendIds(root: DatabaseReference, myId: String): Flow<Set<String>> =
        callbackFlow {
            val ref = root.child("users").child(myId).child("friends")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.children.mapNotNull { it.key }.toSet())
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptySet())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }

    private fun observeAllUsers(root: DatabaseReference): Flow<List<FriendProfile>> =
        callbackFlow {
            val ref = root.child("users")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    // Remote steps are a single dateless scalar that only changes when that
                    // member's own device republishes. A member whose device last published
                    // before today's midnight is showing yesterday's count, so treat it as 0
                    // until they republish today's steps.
                    val startOfToday = getStartOfDay()
                    val users = snapshot.children.mapNotNull { child ->
                        val id = child.key ?: return@mapNotNull null
                        val lastUpdated = child.child("lastUpdated").getValue(Long::class.java) ?: 0L
                        val rawSteps = child.child("steps").getValue(Long::class.java)?.toInt() ?: 0
                        FriendProfile(
                            id = id,
                            name = child.child("name").getValue(String::class.java) ?: "Friend",
                            code = child.child("code").getValue(String::class.java) ?: "",
                            steps = if (lastUpdated < startOfToday) 0 else rawSteps,
                            goal = child.child("goal").getValue(Long::class.java)?.toInt() ?: 10000,
                            lastUpdated = lastUpdated,
                            catBreed = CatBreed.fromId(child.child("catBreed").getValue(String::class.java)),
                            catName = child.child("catName").getValue(String::class.java),
                            catMood = remoteCatMood(
                                child.child("catMood").getValue(String::class.java),
                                lastUpdated,
                                startOfToday
                            )
                        )
                    }
                    trySend(users)
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptyList())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }

    // ---------------- Groups ----------------

    /** Create a new group owned by me. I'm added as the first member. */
    suspend fun createGroup(myId: String, rawName: String): GroupResult {
        val root = db ?: return GroupResult.Error("Not connected")
        val name = rawName.trim().ifEmpty { "My Group" }
        return try {
            val groupId = root.child("groups").push().key
                ?: return GroupResult.Error("Couldn't create group")
            val code = generateGroupCode()
            root.updateChildrenAwait(
                hashMapOf(
                    "/groups/$groupId/name" to name,
                    "/groups/$groupId/code" to code,
                    "/groups/$groupId/createdBy" to myId,
                    "/groups/$groupId/members/$myId" to true,
                    "/groupCodes/$code" to groupId,
                    "/users/$myId/groups/$groupId" to true
                )
            )
            GroupResult.Created(StepGroup(groupId, name, code, myId, setOf(myId)))
        } catch (e: Exception) {
            Log.w(TAG, "createGroup failed", e)
            GroupResult.Error(e.message ?: "Unknown error")
        }
    }

    /** Add a friend to a group. Only the group's creator is allowed to do this. */
    suspend fun addMemberToGroup(groupId: String, requesterId: String, friendId: String): GroupResult {
        val root = db ?: return GroupResult.Error("Not connected")
        return try {
            val createdBy = root.child("groups").child(groupId).child("createdBy")
                .readOnce().getValue(String::class.java)
                ?: return GroupResult.NotFound
            if (createdBy != requesterId) return GroupResult.NotAllowed

            val existing = root.child("groups").child(groupId).child("members").child(friendId)
                .readOnce().getValue(Boolean::class.java)
            if (existing == true) return GroupResult.AlreadyMember

            val name = root.child("users").child(friendId).child("name")
                .readOnce().getValue(String::class.java) ?: "Friend"

            root.updateChildrenAwait(
                hashMapOf(
                    "/groups/$groupId/members/$friendId" to true,
                    "/users/$friendId/groups/$groupId" to true
                )
            )
            GroupResult.MemberAdded(name)
        } catch (e: Exception) {
            Log.w(TAG, "addMemberToGroup failed", e)
            GroupResult.Error(e.message ?: "Unknown error")
        }
    }

    /**
     * Soft-delete a group. Only its creator may delete it.
     *
     * The group vanishes for everyone immediately: we drop it from every member's roster
     * and free its share code so it can't be re-joined. The group record itself is kept
     * with a `deletedAt` tombstone and retained for 30 days before
     * [purgeExpiredDeletedGroups] clears it for good.
     */
    suspend fun deleteGroup(groupId: String, requesterId: String): GroupResult {
        val root = db ?: return GroupResult.Error("Not connected")
        return try {
            val snapshot = root.child("groups").child(groupId).readOnce()
            if (!snapshot.exists()) return GroupResult.NotFound

            val createdBy = snapshot.child("createdBy").getValue(String::class.java)
                ?: return GroupResult.NotFound
            if (createdBy != requesterId) return GroupResult.NotAllowed

            val name = snapshot.child("name").getValue(String::class.java) ?: "Group"
            val code = snapshot.child("code").getValue(String::class.java)
            val memberIds = snapshot.child("members").children.mapNotNull { it.key }

            val updates = hashMapOf<String, Any?>(
                "/groups/$groupId/deletedAt" to System.currentTimeMillis()
            )
            // Free the share code so the dead group can't be joined.
            if (!code.isNullOrEmpty()) updates["/groupCodes/$code"] = null
            // Remove it from every member's roster so it disappears from their UI at once.
            memberIds.forEach { uid -> updates["/users/$uid/groups/$groupId"] = null }

            root.updateChildrenAwait(updates)
            GroupResult.Deleted(name)
        } catch (e: Exception) {
            Log.w(TAG, "deleteGroup failed", e)
            GroupResult.Error(e.message ?: "Unknown error")
        }
    }

    /**
     * Leave a group I'm a member of. The creator can't leave (the group would be left
     * without an owner who can add members or delete it) — they delete it instead.
     */
    suspend fun leaveGroup(groupId: String, myId: String): GroupResult {
        val root = db ?: return GroupResult.Error("Not connected")
        return try {
            val snapshot = root.child("groups").child(groupId).readOnce()
            if (!snapshot.exists() || snapshot.child("deletedAt").exists()) {
                return GroupResult.NotFound
            }
            val createdBy = snapshot.child("createdBy").getValue(String::class.java)
            if (createdBy == myId) return GroupResult.NotAllowed

            val name = snapshot.child("name").getValue(String::class.java) ?: "Group"
            root.updateChildrenAwait(
                hashMapOf<String, Any?>(
                    "/groups/$groupId/members/$myId" to null,
                    "/users/$myId/groups/$groupId" to null
                )
            )
            GroupResult.Left(name)
        } catch (e: Exception) {
            Log.w(TAG, "leaveGroup failed", e)
            GroupResult.Error(e.message ?: "Unknown error")
        }
    }

    /**
     * Opportunistic cleanup: permanently removes any group whose soft-delete tombstone is
     * older than [RETENTION_MS]. Safe to call on every app start — it's a no-op when
     * nothing has expired. With no server or Cloud Function, retention is enforced here.
     */
    suspend fun purgeExpiredDeletedGroups() {
        val root = db ?: return
        try {
            val cutoff = System.currentTimeMillis() - RETENTION_MS
            val groups = root.child("groups").readOnce()
            val updates = hashMapOf<String, Any?>()
            for (child in groups.children) {
                val groupId = child.key ?: continue
                val deletedAt = child.child("deletedAt").getValue(Long::class.java) ?: continue
                if (deletedAt > cutoff) continue
                updates["/groups/$groupId"] = null
                val code = child.child("code").getValue(String::class.java)
                if (!code.isNullOrEmpty()) updates["/groupCodes/$code"] = null
            }
            if (updates.isNotEmpty()) root.updateChildrenAwait(updates)
        } catch (e: Exception) {
            Log.w(TAG, "purgeExpiredDeletedGroups failed", e)
        }
    }

    /** Join an existing group by its share code. */
    suspend fun joinGroupByCode(myId: String, rawCode: String): GroupResult {
        val root = db ?: return GroupResult.Error("Not connected")
        val code = rawCode.trim().uppercase()
        if (code.isEmpty()) return GroupResult.NotFound
        return try {
            val groupId = root.child("groupCodes").child(code).readOnce()
                .getValue(String::class.java) ?: return GroupResult.NotFound

            val existing = root.child("groups").child(groupId).child("members").child(myId)
                .readOnce().getValue(Boolean::class.java)
            if (existing == true) return GroupResult.AlreadyMember

            val name = root.child("groups").child(groupId).child("name")
                .readOnce().getValue(String::class.java) ?: "Group"

            root.updateChildrenAwait(
                hashMapOf(
                    "/groups/$groupId/members/$myId" to true,
                    "/users/$myId/groups/$groupId" to true
                )
            )
            GroupResult.Joined(name)
        } catch (e: Exception) {
            Log.w(TAG, "joinGroupByCode failed", e)
            GroupResult.Error(e.message ?: "Unknown error")
        }
    }

    /** Live list of the groups I belong to. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeMyGroups(myId: String): Flow<List<StepGroup>> {
        val root = db ?: return flowOf(emptyList())
        return observeChildKeys(root.child("users").child(myId).child("groups"))
            .flatMapLatest { groupIds ->
                if (groupIds.isEmpty()) flowOf(emptyList())
                else combine(groupIds.map { gid -> observeGroup(root, gid) }) { groups ->
                    groups.filterNotNull().sortedBy { it.name.lowercase() }
                }
            }
    }

    /**
     * Live leaderboard for a single group: all its members, newest step counts first.
     * My own row is flagged so the UI can highlight it.
     */
    fun observeGroupLeaderboard(myId: String, groupId: String): Flow<List<FriendProfile>> {
        val root = db ?: return flowOf(emptyList())
        return combine(
            observeChildKeys(root.child("groups").child(groupId).child("members")),
            observeAllUsers(root)
        ) { memberIds, allUsers ->
            allUsers
                .filter { it.id in memberIds }
                .map { if (it.id == myId) it.copy(isMe = true) else it }
                .sortedByDescending { it.steps }
        }
    }

    private fun observeGroup(root: DatabaseReference, groupId: String): Flow<StepGroup?> =
        callbackFlow {
            val ref = root.child("groups").child(groupId)
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    // Treat a non-existent or soft-deleted (tombstoned) group as gone, so a
                    // stale membership backref never renders a dead group.
                    if (!snapshot.exists() || snapshot.child("deletedAt").exists()) {
                        trySend(null)
                        return
                    }
                    trySend(
                        StepGroup(
                            id = groupId,
                            name = snapshot.child("name").getValue(String::class.java) ?: "Group",
                            code = snapshot.child("code").getValue(String::class.java) ?: "",
                            createdBy = snapshot.child("createdBy").getValue(String::class.java) ?: "",
                            memberIds = snapshot.child("members").children
                                .mapNotNull { it.key }.toSet()
                        )
                    )
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(null)
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }

    /** Streams the set of child keys under [ref] (used for member/group id lists). */
    private fun observeChildKeys(ref: DatabaseReference): Flow<Set<String>> =
        callbackFlow {
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    trySend(snapshot.children.mapNotNull { it.key }.toSet())
                }
                override fun onCancelled(error: DatabaseError) {
                    trySend(emptySet())
                }
            }
            ref.addValueEventListener(listener)
            awaitClose { ref.removeEventListener(listener) }
        }

    /** Start of the current day in the device's local timezone, in millis. */
    /**
     * A member's published mood goes stale when their phone stops republishing (nobody walks
     * at night). Show their cat asleep at bedtime and until they've published today.
     */
    private fun remoteCatMood(published: String?, lastUpdated: Long, startOfToday: Long): CatMood {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        if (hour >= CatMoods.BEDTIME_HOUR || hour < CatMoods.WAKE_WINDOW_START_HOUR) return CatMood.ASLEEP
        if (lastUpdated < startOfToday) return CatMood.ASLEEP
        return CatMood.entries.firstOrNull { it.name == published } ?: CatMood.ASLEEP
    }

    private fun getStartOfDay(): Long =
        java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis

    /** Short, unambiguous share code for a group (same alphabet as friend codes). */
    private fun generateGroupCode(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val uuid = UUID.randomUUID().toString().replace("-", "")
        return (0 until 6).joinToString("") { i ->
            val chunk = uuid.substring(i * 2, i * 2 + 2)
            alphabet[chunk.toInt(16) % alphabet.length].toString()
        }
    }

    companion object {
        private const val TAG = "FriendsRepository"
        /** How long a soft-deleted group is retained before it's purged for good. */
        private const val RETENTION_MS = 30L * 24 * 60 * 60 * 1000 // 30 days
        private const val DATABASE_URL =
            "https://stepcounter-d43d0-default-rtdb.asia-southeast1.firebasedatabase.app"
    }
}

/** One-shot read as a coroutine. */
private suspend fun DatabaseReference.readOnce(): DataSnapshot =
    suspendCancellableCoroutine { cont ->
        addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (cont.isActive) cont.resume(snapshot)
            }
            override fun onCancelled(error: DatabaseError) {
                if (cont.isActive) cont.resumeWith(Result.failure(error.toException()))
            }
        })
    }

/** updateChildren as a suspend fun. A null value deletes that path. */
private suspend fun DatabaseReference.updateChildrenAwait(updates: Map<String, Any?>) =
    suspendCancellableCoroutine { cont ->
        updateChildren(updates) { error, _ ->
            if (error == null) {
                if (cont.isActive) cont.resume(Unit)
            } else {
                if (cont.isActive) cont.resumeWith(Result.failure(error.toException()))
            }
        }
    }
