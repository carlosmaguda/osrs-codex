package com.glie.codex;

import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.inject.Singleton;

/**
 * Kill counts and personal bests, picked up from the game messages the client already
 * shows you. Boss KC has no varbit and no API getter, so reading the chat is the only
 * way to know it — the same thing RuneLite's own Chat Commands plugin does.
 *
 * Values persist across sessions in the JSON: once a boss has been seen, its last known
 * count stays until the game reports a newer one.
 */
@Singleton
class KillCounts
{
	// "Your Sarachnis kill count is: 42." / "Your completed Chambers of Xeric count is: 7."
	private static final Pattern KC = Pattern.compile(
		"Your (?:completed )?(?<boss>.+?) (?:kill |lap |completion |harvest |)count is: ?(?<count>[\\d,]+)\\b",
		Pattern.CASE_INSENSITIVE);

	// "Your subdued Wintertodt count is: 12."
	private static final Pattern SUBDUED = Pattern.compile(
		"Your (?<boss>subdued .+?) count is: ?(?<count>[\\d,]+)\\b",
		Pattern.CASE_INSENSITIVE);

	// "Fight duration: 1:23. Personal best: 1:10."
	private static final Pattern PB = Pattern.compile(
		"(?:Personal best: |Duration: )(?<time>[\\d:.]+)", Pattern.CASE_INSENSITIVE);

	private final Map<String, Integer> counts = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
	private String lastBoss = null;

	/**
	 * @return true when the message changed something worth writing out
	 */
	boolean onMessage(String message)
	{
		if (message == null || message.isEmpty())
		{
			return false;
		}

		Matcher m = SUBDUED.matcher(message);
		if (!m.find())
		{
			m = KC.matcher(message);
			if (!m.find())
			{
				return false;
			}
		}

		String boss = m.group("boss").trim();
		int n;
		try
		{
			n = Integer.parseInt(m.group("count").replace(",", ""));
		}
		catch (NumberFormatException ex)
		{
			return false;
		}

		lastBoss = boss;
		Integer old = counts.put(boss, n);
		return old == null || old != n;
	}

	/** Restores counts remembered from a previous session. */
	void restaurar(Map<String, Integer> antigos)
	{
		if (antigos != null)
		{
			counts.putAll(antigos);
		}
	}

	Map<String, Integer> snapshot()
	{
		return new TreeMap<>(counts);
	}

	String lastBoss()
	{
		return lastBoss;
	}

	void clear()
	{
		counts.clear();
		lastBoss = null;
	}
}
