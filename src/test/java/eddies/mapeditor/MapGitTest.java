package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Publish's Upload: the map's folder pushed with the installed Git, to a repository on disk. */
final class MapGitTest {
  @TempDir Path folder;

  /** A map's folder with a backup and one of Draw's layers in it. */
  private Path givenMap() throws IOException {
    final Path map = Files.createDirectories(folder.resolve("my_map"));
    Files.writeString(map.resolve("map.yml"), "map_name: My map\nversion: 1\n");
    Files.writeString(map.resolve("map.yml.bak"), "map_name: My\n");
    Files.createDirectories(map.resolve("map").resolve("draw"));
    Files.writeString(map.resolve("map").resolve("draw").resolve("land.png"), "layer");
    Files.writeString(map.resolve("map").resolve("map.properties"), "map.width=100\n");
    return map;
  }

  /** An empty repository to upload to, as GitHub makes one. */
  private Path givenRepository() throws IOException {
    assumeTrue(MapGit.installed(), "needs git");
    MapGit.git(folder, "init", "--bare", "remote.git");
    return folder.resolve("remote.git");
  }

  @DisplayName("A first upload makes the folder a repository and pushes the map, not its leftovers")
  @Test
  void uploadsTheMapWithoutLeftovers() throws IOException {
    // given
    final Path repository = givenRepository();
    final Path map = givenMap();

    // when
    MapGit.upload(map, repository.toString(), "Version 1");

    // then
    assertThat(MapGit.git(repository, "ls-tree", "-r", "--name-only", "HEAD").lines())
        .as("the map's files, without the backup and Draw's layer")
        .containsExactlyInAnyOrder("map.yml", "map/map.properties");
    assertThat(MapGit.remote(map))
        .as("the address is kept for the next upload")
        .contains(repository.toString());
    assertThat(Files.readString(map.resolve("map.yml.bak")))
        .as("no file of the folder is touched")
        .isEqualTo("map_name: My\n");
  }

  @DisplayName("An update is one more commit; an upload with nothing changed makes none")
  @Test
  void uploadsAnUpdate() throws IOException {
    // given a map uploaded once
    final Path repository = givenRepository();
    final Path map = givenMap();
    MapGit.upload(map, repository.toString(), "Version 1");

    // when
    MapGit.upload(map, repository.toString(), "Version 1");
    Files.writeString(map.resolve("map.yml"), "map_name: My map\nversion: 2\n");
    MapGit.upload(map, repository.toString(), "Version 2");

    // then
    assertThat(MapGit.git(repository, "log", "--format=%s").lines())
        .as("newest first; the upload without a change in between made no commit")
        .containsExactly("Version 2", "Version 1");
  }

  @DisplayName("An address that is none is refused with Git's words; a plain folder has no address")
  @Test
  void refusesNoAddress() throws IOException {
    // given
    assumeTrue(MapGit.installed(), "needs git");
    final Path map = givenMap();
    final Optional<String> before = MapGit.remote(map);

    // when, then
    assertThat(before).as("not yet a repository").isEmpty();
    assertThatThrownBy(() -> MapGit.upload(map, "--upload-pack=evil", "Version 1"))
        .as("never passed to git as an option")
        .isInstanceOf(IOException.class);
    assertThat(Files.exists(map.resolve(".git"))).as("nothing made for it").isFalse();
    assertThatThrownBy(
            () -> MapGit.upload(map, folder.resolve("nowhere.git").toString(), "Version 1"))
        .as("git says why")
        .isInstanceOf(IOException.class)
        .hasMessageContaining("nowhere.git");
  }

  @DisplayName("A folder that came with a .git runs no hook of it and still leaves the backups out")
  @Test
  void runsNoHookOfTheFolder() throws IOException {
    // given a repository with a hook that refuses every commit, and an exclude file whose last
    // line has no line break
    final Path repository = givenRepository();
    final Path map = givenMap();
    MapGit.git(map, "init");
    final Path hook = map.resolve(".git").resolve("hooks").resolve("pre-commit");
    Files.createDirectories(hook.getParent());
    Files.writeString(hook, "#!/bin/sh\nexit 1\n");
    hook.toFile().setExecutable(true);
    Files.writeString(map.resolve(".git").resolve("info").resolve("exclude"), "*.tmp");

    // when
    MapGit.upload(map, repository.toString(), "Version 1");

    // then
    assertThat(MapGit.git(repository, "ls-tree", "-r", "--name-only", "HEAD").lines())
        .as("committed past the hook, the backup and Draw's layer left out")
        .containsExactlyInAnyOrder("map.yml", "map/map.properties");
  }

  @DisplayName("A folder whose .git is a file, a worktree or submodule, is refused untouched")
  @Test
  void refusesAWorktree() throws IOException {
    // given
    assumeTrue(MapGit.installed(), "needs git");
    final Path map = givenMap();
    Files.writeString(map.resolve(".git"), "gitdir: elsewhere\n");

    // when, then
    assertThatThrownBy(() -> MapGit.upload(map, folder.resolve("remote.git").toString(), "1"))
        .as("its exclude file is elsewhere: no upload with the backups in it")
        .isInstanceOf(IOException.class)
        .hasMessageContaining("worktree");
    assertThat(Files.readString(map.resolve(".git")))
        .as("left as it was")
        .isEqualTo("gitdir: elsewhere\n");
  }
}
