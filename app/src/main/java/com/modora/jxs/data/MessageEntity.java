package com.modora.jxs.data;

import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "messages", indices = {@Index("sessionId")})
public class MessageEntity {
    @PrimaryKey(autoGenerate = true) public long id;
    public long sessionId;
    public String role;
    public String content;
    public long createdAt;
    public int tokensIn;
    public int tokensOut;
    public String model;
    public String error;
    public String attachments;
}
