package com.glie.codex;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.ConfigSection;
import net.runelite.client.config.Range;

@ConfigGroup(CodexConfig.GROUP)
public interface CodexConfig extends Config
{
	String GROUP = "codex";

	@ConfigSection(
		name = "What to read",
		description = "Which parts of your account state end up in the JSON",
		position = 0
	)
	String whatSection = "what";

	@ConfigSection(
		name = "Advanced",
		description = "Raw output, useful when a piece of state has no named varbit",
		position = 10,
		closedByDefault = true
	)
	String advancedSection = "advanced";

	@ConfigItem(
		keyName = "readVarbits",
		name = "Named state",
		description = "Every named varbit the client knows — charting, collection log, music, achievements, quests, areas",
		section = whatSection,
		position = 1
	)
	default boolean readVarbits()
	{
		return true;
	}

	@ConfigItem(
		keyName = "readQuests",
		name = "Quests",
		description = "State of every quest and miniquest the client knows about",
		section = whatSection,
		position = 2
	)
	default boolean readQuests()
	{
		return true;
	}

	@ConfigItem(
		keyName = "readSkills",
		name = "Skills",
		description = "Real level, boosted level and exact experience for every skill",
		section = whatSection,
		position = 2
	)
	default boolean readSkills()
	{
		return true;
	}

	@ConfigItem(
		keyName = "readKillCounts",
		name = "Kill counts",
		description = "Boss and activity counts, read from the game messages the client already shows you. No varbit holds these",
		section = whatSection,
		position = 4
	)
	default boolean readKillCounts()
	{
		return true;
	}

	@ConfigItem(
		keyName = "readContainers",
		name = "Inventory, equipment and bank",
		description = "Your carried items, worn gear and bank. The bank is remembered from the "
			+ "last time you opened it, since the game only sends it while it is open",
		section = whatSection,
		position = 5
	)
	default boolean readContainers()
	{
		return true;
	}

	@Range(min = 2, max = 600)
	@ConfigItem(
		keyName = "intervalSeconds",
		name = "Write every (s)",
		description = "How often codex.json is rewritten",
		section = whatSection,
		position = 3
	)
	default int intervalSeconds()
	{
		return 5;
	}

	@ConfigItem(
		keyName = "readVarps",
		name = "Raw varps",
		description = "The complete varp array. Large, and only needed to track down state that has no named varbit yet",
		section = advancedSection,
		position = 11
	)
	default boolean readVarps()
	{
		return false;
	}

	@ConfigItem(
		keyName = "logChanges",
		name = "Log every change",
		description = "Append each varbit change to changes.jsonl. Use this to pin down where a piece of state lives",
		section = advancedSection,
		position = 12
	)
	default boolean logChanges()
	{
		return false;
	}
}
