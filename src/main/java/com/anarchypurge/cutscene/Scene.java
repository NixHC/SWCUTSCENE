package com.anarchypurge.cutscene;

import org.bukkit.entity.Player;

/** A cutscene playing for one player. */
public interface Scene {
    Player player();
    int slot();
    void start();
    void end(boolean restore);
}
