package com.example

import com.example.data.AppConfig
import com.example.data.MemberInvite
import com.example.data.PrimaryWorkspaceConfig
import com.example.data.SyncSnapshot
import com.example.data.UserRole
import com.example.data.WorkspaceAccessState
import com.example.data.WorkspaceInfo
import com.example.ui.MemberInvitesResult
import com.example.ui.resolveMemberWorkspaceAccess
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessResolutionTest {

    private val primaryCfg = PrimaryWorkspaceConfig(
        workspaceId = "ws_primary",
        workspaceTitle = "Gudang Pusat"
    )

    private val cachedWorkspace = WorkspaceInfo(
        workspaceId = "ws_primary",
        title = "Gudang Pusat",
        ownerEmail = AppConfig.DEFAULT_ADMIN_EMAIL,
        role = UserRole.PIC,
        isOwner = false
    )

    private val matchingInvite = MemberInvite(
        id = "ws_primary",
        workspaceId = "ws_primary",
        workspaceTitle = "Gudang Lama",
        ownerEmail = AppConfig.DEFAULT_ADMIN_EMAIL,
        role = UserRole.PIC.wireValue
    )

    @Test
    fun emptyCacheSnapshotWhileOnline_staysCheckingInsteadOfUnauthorized() {
        val result = resolveMemberWorkspaceAccess(
            primaryCfg = primaryCfg,
            invitesResult = MemberInvitesResult(
                snapshot = SyncSnapshot(items = emptyList(), isFromCache = true),
                hasError = false
            ),
            isOnline = true,
            cachedWorkspace = null,
            email = "pic@example.com",
            displayName = "PIC User"
        )
        assertEquals(WorkspaceAccessState.Checking, result)
    }

    @Test
    fun emptyCacheSnapshotWhileOnline_preservesCachedWorkspace() {
        val result = resolveMemberWorkspaceAccess(
            primaryCfg = primaryCfg,
            invitesResult = MemberInvitesResult(
                snapshot = SyncSnapshot(items = emptyList(), isFromCache = true),
                hasError = false
            ),
            isOnline = true,
            cachedWorkspace = cachedWorkspace,
            email = "pic@example.com",
            displayName = "PIC User"
        )
        assertEquals(WorkspaceAccessState.Authorized(cachedWorkspace), result)
    }

    @Test
    fun transientErrorWithoutCache_staysChecking() {
        val result = resolveMemberWorkspaceAccess(
            primaryCfg = primaryCfg,
            invitesResult = MemberInvitesResult(hasError = true),
            isOnline = true,
            cachedWorkspace = null,
            email = "pic@example.com",
            displayName = "PIC User"
        )
        assertEquals(WorkspaceAccessState.Checking, result)
    }

    @Test
    fun transientErrorWithCache_preservesAuthorizedCachedWorkspace() {
        val result = resolveMemberWorkspaceAccess(
            primaryCfg = primaryCfg,
            invitesResult = MemberInvitesResult(hasError = true),
            isOnline = true,
            cachedWorkspace = cachedWorkspace,
            email = "pic@example.com",
            displayName = "PIC User"
        )
        assertEquals(WorkspaceAccessState.Authorized(cachedWorkspace), result)
    }

    @Test
    fun confirmedServerEmptySnapshotWhileOnline_returnsUnauthorized() {
        val result = resolveMemberWorkspaceAccess(
            primaryCfg = primaryCfg,
            invitesResult = MemberInvitesResult(
                snapshot = SyncSnapshot(items = emptyList(), isFromCache = false),
                hasError = false
            ),
            isOnline = true,
            cachedWorkspace = cachedWorkspace,
            email = "pic@example.com",
            displayName = "PIC User"
        )
        assertTrue(result is WorkspaceAccessState.Unauthorized)
        val unauthorized = result as WorkspaceAccessState.Unauthorized
        assertEquals("pic@example.com", unauthorized.email)
        assertEquals("PIC User", unauthorized.displayName)
    }

    @Test
    fun confirmedServerMatchingInvite_returnsAuthorizedWithLiveTitle() {
        val result = resolveMemberWorkspaceAccess(
            primaryCfg = primaryCfg,
            invitesResult = MemberInvitesResult(
                snapshot = SyncSnapshot(items = listOf(matchingInvite), isFromCache = false),
                hasError = false
            ),
            isOnline = true,
            cachedWorkspace = null,
            email = "pic@example.com",
            displayName = "PIC User"
        )
        assertEquals(
            WorkspaceAccessState.Authorized(
                cachedWorkspace.copy(title = "Gudang Pusat")
            ),
            result
        )
    }

    @Test
    fun offlineWithCachedWorkspace_returnsAuthorized() {
        val result = resolveMemberWorkspaceAccess(
            primaryCfg = primaryCfg,
            invitesResult = MemberInvitesResult(
                snapshot = SyncSnapshot(items = emptyList(), isFromCache = false),
                hasError = false
            ),
            isOnline = false,
            cachedWorkspace = cachedWorkspace,
            email = "pic@example.com",
            displayName = "PIC User"
        )
        assertEquals(WorkspaceAccessState.Authorized(cachedWorkspace), result)
    }

    @Test
    fun offlineWithoutCachedWorkspace_returnsUnauthorized() {
        val result = resolveMemberWorkspaceAccess(
            primaryCfg = primaryCfg,
            invitesResult = MemberInvitesResult(
                snapshot = SyncSnapshot(items = emptyList(), isFromCache = true),
                hasError = false
            ),
            isOnline = false,
            cachedWorkspace = null,
            email = "pic@example.com",
            displayName = "PIC User"
        )
        assertTrue(result is WorkspaceAccessState.Unauthorized)
    }
}
