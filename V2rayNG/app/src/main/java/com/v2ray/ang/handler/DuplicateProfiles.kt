package com.v2ray.ang.handler

import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.extension.isComplexType

internal object DuplicateProfiles {

    /**
     * Finds the GUIDs of servers that repeat the connection settings of an earlier server in the list.
     * Custom configs, policy groups and proxy chains are never duplicates.
     */
    fun findDuplicates(servers: List<ServersCache>): List<String> {
        val seen = HashSet<ProfileItem>()
        return servers
            .filter { !it.profile.configType.isComplexType() && !seen.add(it.profile.duplicateIdentity()) }
            .map { it.guid }
    }
}
