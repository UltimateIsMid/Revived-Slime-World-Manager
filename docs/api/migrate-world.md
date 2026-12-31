# Moving and renaming worlds

## Moving to another data source

```java
swm.asyncMigrateWorld("lobby", swm.getLoader("file"), swm.getLoader("mysql"));
```

The world is copied to the new data source, and then deleted from the old one. It must not be in use, or you'll get a
`WorldInUseException`. `WorldAlreadyExistsException` means that the new data source has a world with this name.

## Renaming

```java
swm.asyncRenameWorld("lobby", "hub", loader);
```

The world must not be loaded, not even as a read-only one. The exceptions are the same.

## worlds.yml

Neither of these changes `worlds.yml`. Use [`WorldConfigs`](world-configs.md) for that.
