package com.grinderwolf.swm.plugin.loaders;

import com.grinderwolf.swm.api.exceptions.UnknownWorldException;
import com.grinderwolf.swm.api.exceptions.WorldInUseException;
import com.grinderwolf.swm.api.loaders.SlimeLoader;
import com.mongodb.MongoException;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.gridfs.GridFSBucket;
import com.mongodb.client.gridfs.GridFSBuckets;
import com.mongodb.client.gridfs.model.GridFSFile;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.Indexes;
import com.mongodb.client.model.UpdateOptions;
import com.mongodb.client.model.Updates;
import org.bson.Document;
import org.bson.types.ObjectId;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

/**
 * Stores worlds in MongoDB, using the same collections as SWM and ASWM.
 */
public final class MongoLoader implements SlimeLoader, Closeable {

    private final MongoClient client;
    private final MongoCollection<Document> worlds;
    private final GridFSBucket bucket;
    private final LockKeeper locks;

    private interface Operation<T> {

        T run();
    }

    public MongoLoader(String uri, String databaseName, String collection, Logger logger) throws IOException {
        client = MongoClients.create(uri);

        try {
            MongoDatabase database = client.getDatabase(databaseName);
            worlds = database.getCollection(collection);
            bucket = GridFSBuckets.create(database, collection);
            worlds.createIndex(Indexes.ascending("name"), new IndexOptions().unique(true));
            // Very old SWM versions stored locks as booleans
            worlds.updateMany(Filters.in("locked", true, false), Updates.set("locked", 0L));
        } catch (MongoException ex) {
            client.close();
            throw new IOException(ex);
        }

        locks = new LockKeeper("MongoDB", logger, this::refreshLock);
    }

    private static <T> T run(Operation<T> operation) throws IOException {
        try {
            return operation.run();
        } catch (MongoException ex) {
            throw new IOException(ex);
        }
    }

    private void refreshLock(String worldName) throws IOException {
        run(() -> worlds.updateOne(Filters.eq("name", worldName), Updates.set("locked", System.currentTimeMillis())));
    }

    @Override
    public byte[] loadWorld(String worldName, boolean readOnly) throws UnknownWorldException, WorldInUseException, IOException {
        if (!readOnly) {
            long now = System.currentTimeMillis();

            // Checking and locking in a single query makes sure two servers can't get the same lock
            if (run(() -> worlds.updateOne(Filters.and(Filters.eq("name", worldName), Filters.lt("locked", now - LockKeeper.MAX_LOCK_TIME)),
                    Updates.set("locked", now))).getMatchedCount() == 0) {
                if (!worldExists(worldName)) {
                    throw new UnknownWorldException(worldName);
                }

                throw new WorldInUseException(worldName);
            }

            locks.add(worldName);
        } else if (!worldExists(worldName)) {
            throw new UnknownWorldException(worldName);
        }

        try {
            return run(() -> {
                ByteArrayOutputStream stream = new ByteArrayOutputStream();
                bucket.downloadToStream(worldName, stream); // Downloads the most recent revision
                return stream.toByteArray();
            });
        } catch (IOException ex) {
            if (!readOnly) {
                unlockWorld(worldName);
            }

            throw ex;
        }
    }

    @Override
    public boolean worldExists(String worldName) throws IOException {
        return run(() -> worlds.find(Filters.eq("name", worldName)).first()) != null;
    }

    @Override
    public List<String> listWorlds() throws IOException {
        return run(() -> {
            List<String> names = new ArrayList<>();

            for (Document document : worlds.find()) {
                names.add(document.getString("name"));
            }

            return names;
        });
    }

    @Override
    public void saveWorld(String worldName, byte[] serializedWorld, boolean lock) throws IOException {
        run(() -> {
            // The previous revisions are deleted last, so there's always a complete one
            ObjectId id = bucket.uploadFromStream(worldName, new ByteArrayInputStream(serializedWorld));
            deleteFiles(worldName, id);

            return worlds.updateOne(Filters.eq("name", worldName),
                    lock ? Updates.set("locked", System.currentTimeMillis()) : Updates.setOnInsert("locked", 0L), new UpdateOptions().upsert(true));
        });

        if (lock) {
            locks.add(worldName);
        }
    }

    private void deleteFiles(String worldName, ObjectId except) {
        for (GridFSFile file : bucket.find(Filters.eq("filename", worldName)).into(new ArrayList<>())) {
            if (!file.getObjectId().equals(except)) {
                bucket.delete(file.getObjectId());
            }
        }
    }

    @Override
    public void unlockWorld(String worldName) throws UnknownWorldException, IOException {
        locks.remove(worldName);

        if (run(() -> worlds.updateOne(Filters.eq("name", worldName), Updates.set("locked", 0L))).getMatchedCount() == 0) {
            throw new UnknownWorldException(worldName);
        }
    }

    @Override
    public boolean isWorldLocked(String worldName) throws UnknownWorldException, IOException {
        Document document = run(() -> worlds.find(Filters.eq("name", worldName)).first());

        if (document == null) {
            throw new UnknownWorldException(worldName);
        }

        return locks.contains(worldName) || System.currentTimeMillis() - document.getLong("locked") <= LockKeeper.MAX_LOCK_TIME;
    }

    @Override
    public void deleteWorld(String worldName) throws UnknownWorldException, IOException {
        locks.remove(worldName);

        if (run(() -> {
            deleteFiles(worldName, null);
            return worlds.deleteOne(Filters.eq("name", worldName));
        }).getDeletedCount() == 0) {
            throw new UnknownWorldException(worldName);
        }
    }

    @Override
    public void close() {
        locks.close();
        client.close();
    }
}
