package com.chatApp.cloudChat.model;
import jakarta.persistence.*;
@Entity
public class NebulaResource {
 @Id public String id;
 public String type;
 public Long roomId;
 public Long ownerId;
 @Lob @Column(columnDefinition="CLOB") public String payload;
 @ElementCollection
 @CollectionTable(name = "nebula_visible_rooms", joinColumns = @JoinColumn(name = "resource_id"),
         indexes = @Index(name = "idx_nebula_visible_room", columnList = "room_id,resource_id"))
 @Column(name = "room_id", nullable = false)
 public java.util.Set<Long> visibleRooms = new java.util.HashSet<>();
 public Boolean visibilityIndexed;
 public NebulaResource() {}
}
