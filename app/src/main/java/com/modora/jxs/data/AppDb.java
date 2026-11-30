package com.modora.jxs.data;

import androidx.room.Database;
import androidx.room.RoomDatabase;

@Database(entities = {
        SessionEntity.class, MessageEntity.class, ProviderEntity.class,
        ModelEntity.class, ProjectEntity.class, PromptEntity.class
}, version = 1, exportSchema = false)
public abstract class AppDb extends RoomDatabase {
    public abstract SessionDao sessions();
    public abstract MessageDao messages();
    public abstract ProviderDao providers();
    public abstract ModelDao models();
    public abstract ProjectDao projects();
    public abstract PromptDao prompts();
}
