# Changing messages

Everything the plugin says to players and in reply to commands is inside `plugins/SlimeWorldManager/messages.yml`, along with the help
page and the reasons why something didn't work. Run `/swm reload` after changing it.

```yaml
prefix: '&9&lSWM &7>> '
create:
  start: '&7Creating world {world}...'
  done: '&aWorld {world} created. Use /swm goto {world} to get there.'
```

- **Colors** are written like `&a` or `&l`.
- **Placeholders** such as `{world}` are replaced. Each message has the ones it uses by default. You can move them
  or leave them out.
- **To hide a message**, set it to `''`. To get rid of the prefix, do the same with `prefix`.
- **For several lines**, use a list:

  ```yaml
  save:
    done:
      - '&aWorld {world} saved.'
      - '&7Well done!'
  ```
- Put texts into quotes. Inside of `'single quotes'`, write `''` for an apostrophe.

Many errors consist of two parts: `error.failed` puts one of the texts below `problem` and one below `reason` together.

## After an update

New messages aren't added to your file, but they work anyway: whatever is missing is taken from the plugin. To see all of them,
rename your file, restart the server, and compare it with the new one.

If the file isn't valid, `/swm reload` tells you so and keeps the previous messages. When the server starts, the default ones are used.

## What can't be changed

Lines that are only written to the log, technical errors from Java or a database, and the names of commands and settings.
