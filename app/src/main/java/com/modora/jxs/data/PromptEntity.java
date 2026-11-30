package com.modora.jxs.data;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "prompts")
public class PromptEntity {
    @PrimaryKey(autoGenerate = true) public long id;
    public String title;
    public String text;
    public long createdAt;
}
