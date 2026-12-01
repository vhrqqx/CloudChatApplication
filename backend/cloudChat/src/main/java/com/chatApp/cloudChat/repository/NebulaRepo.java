package com.chatApp.cloudChat.repository;
import com.chatApp.cloudChat.model.NebulaResource;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.Optional;
public interface NebulaRepo extends JpaRepository<NebulaResource,String> {
 @Lock(LockModeType.PESSIMISTIC_WRITE)
 @Query("""
        select n from NebulaResource n
        where n.roomId = :roomId
           or :roomId member of n.visibleRooms
           or n.visibilityIndexed is null
        order by n.id
        """)
 java.util.List<NebulaResource> lockForRoomPurge(@Param("roomId") Long roomId);

 @Query("select n from NebulaResource n where n.id > :after and exists (select 1 from ConversationMember m where m.user.id = :user and m.conversation.id member of n.visibleRooms) order by n.id")
 java.util.List<NebulaResource> visibleAfter(@Param("user") Long user, @Param("after") String after, org.springframework.data.domain.Pageable limit);

 @Query("select n.id from NebulaResource n where n.visibilityIndexed is null order by n.id")
 java.util.List<String> unindexed(org.springframework.data.domain.Pageable limit);

 @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select n from NebulaResource n where n.id=:id") Optional<NebulaResource> locked(@Param("id") String id);
}
