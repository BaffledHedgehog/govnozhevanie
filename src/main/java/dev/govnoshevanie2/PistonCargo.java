package dev.govnoshevanie2;

import net.minecraft.nbt.CompoundTag;

/** Durable, server-only ownership held by the native moving block entity. */
public interface PistonCargo {
    CompoundTag gv2$cargo();
    void gv2$cargo(CompoundTag cargo);
}
