package com.modora.jxs.data;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "sessions")
public class SessionEntity {
    @PrimaryKey(autoGenerate = true) public long id;
    public String title;
    public long projectId;
    public long createdAt;
    public long updatedAt;
    public int pinned;
}
