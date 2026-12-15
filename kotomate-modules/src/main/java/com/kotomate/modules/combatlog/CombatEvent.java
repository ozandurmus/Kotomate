package com.kotomate.modules.combatlog;

/** One line of the game's Info box, understood. {@code atMs}: when the line was first seen. */
public sealed interface CombatEvent {
    long atMs();

    /** "Using Sever": a skill went out. */
    record SkillUsed(String skill, long atMs) implements CombatEvent {
    }

    /** "35 MP used" / "12 SP Used": what the skill cost; {@code kind} is MP, SP or HP. */
    record ResourceUsed(int amount, String kind, long atMs) implements CombatEvent {
    }

    /** "Zombie received 1234 damage"; {@code target} may be empty when it could not be read. */
    record Damage(String target, int amount, long atMs) implements CombatEvent {
    }

    /** "Beginning attack on Zombie". */
    record AttackStart(String target, long atMs) implements CombatEvent {
    }

    /** "Stop Attack". */
    record AttackStop(long atMs) implements CombatEvent {
    }

    /** "Skill failed" (cast refused: too early, out of range ...). */
    record SkillFailed(long atMs) implements CombatEvent {
    }
}
