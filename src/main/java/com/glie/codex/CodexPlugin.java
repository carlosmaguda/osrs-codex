package com.glie.codex;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.inject.Provides;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import javax.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Quest;
import net.runelite.api.Skill;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.events.VarbitChanged;
import net.runelite.client.RuneLite;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;

/**
 * Writes your account state — skills, quests, achievements, collection log flags and
 * kill counts — to JSON under .runelite/codex/.
 *
 * Deliberately one-way: this plugin only ever writes local files. It opens no ports,
 * makes no network requests and accepts no commands, so nothing outside the client
 * can drive the game through it.
 */
@Slf4j
@PluginDescriptor(
	name = "Codex",
	description = "Exports your skills, quests, achievements, collection log and kill counts to JSON",
	tags = {"data", "export", "completionist", "collection", "varbit"}
)
public class CodexPlugin extends Plugin
{
	private static final File DIR = new File(RuneLite.RUNELITE_DIR, "codex");
	private static final File OUT = new File(DIR, "codex.json");
	private static final File TMP = new File(DIR, "codex.json.tmp");
	private static final File CHANGES = new File(DIR, "changes.jsonl");
	private static final String VARBIT_RESOURCE = "varbits.txt";
	private static final int MAX_PENDING = 8192;

	/** id and name of every varbit the client has a name for. */
	private static final class Named
	{
		final String name;
		final int id;

		Named(String name, int id)
		{
			this.name = name;
			this.id = id;
		}
	}

	@Inject
	private Client client;

	@Inject
	private ClientThread clientThread;

	@Inject
	private ScheduledExecutorService executor;

	@Inject
	private Gson gson;

	@Inject
	private CodexConfig config;


	@Inject
	private KillCounts killCounts;

	@Inject
	private Containers containers;

	@Inject
	private SharedBank sharedBank;

	/** quando cada secção foi vista pela última vez com dados reais */
	private final Map<String, Long> visto = new LinkedHashMap<>();

	private final List<Named> named = new ArrayList<>();
	private final Deque<String> pending = new ArrayDeque<>();
	private ScheduledFuture<?> task;

	@Provides
	CodexConfig provideConfig(ConfigManager configManager)
	{
		return configManager.getConfig(CodexConfig.class);
	}

	@Override
	protected void startUp()
	{
		//noinspection ResultOfMethodCallIgnored
		DIR.mkdirs();
		loadNames();
		recuperar();
		task = executor.scheduleWithFixedDelay(
			this::tick, 3, Math.max(2, config.intervalSeconds()), TimeUnit.SECONDS);
		log.info("Codex started: {} named varbits, writing to {}", named.size(), DIR);
	}

	@Override
	protected void shutDown()
	{
		if (task != null)
		{
			task.cancel(false);
			task = null;
		}
		named.clear();
		synchronized (pending)
		{
			pending.clear();
		}
		log.info("Codex stopped");
	}

	/**
	 * Reads back the file we wrote last session so the bank, the shared bank and the kill
	 * counts survive a restart. Without this every client launch would demand a trip to
	 * the bank before the data was complete again.
	 */
	private void recuperar()
	{
		if (!OUT.exists())
		{
			return;
		}
		try
		{
			String txt = new String(Files.readAllBytes(OUT.toPath()), StandardCharsets.UTF_8);
			JsonObject antigo = gson.fromJson(txt, JsonObject.class);
			if (antigo == null)
			{
				return;
			}

			JsonObject fr = antigo.getAsJsonObject("freshness");
			java.util.function.Function<String, Long> quando = secao ->
			{
				if (fr != null && fr.has(secao))
				{
					JsonObject o = fr.getAsJsonObject(secao);
					if (o.has("lastSeen") && !o.get("lastSeen").isJsonNull())
					{
						return o.get("lastSeen").getAsLong();
					}
				}
				return antigo.has("timestamp") ? antigo.get("timestamp").getAsLong() : 0L;
			};

			if (antigo.has("bank"))
			{
				long t = quando.apply("bank");
				containers.restaurar(antigo.getAsJsonObject("bank"), t);
				visto.put("bank", t);
			}
			if (antigo.has("sharedBank"))
			{
				long t = quando.apply("sharedBank");
				sharedBank.restaurar(antigo.getAsJsonObject("sharedBank"), t);
				visto.put("sharedBank", t);
			}
			if (antigo.has("killCounts"))
			{
				java.util.Map<String, Integer> kc = new java.util.HashMap<>();
				antigo.getAsJsonObject("killCounts").entrySet()
					.forEach(e -> kc.put(e.getKey(), e.getValue().getAsInt()));
				killCounts.restaurar(kc);
				visto.put("killCounts", quando.apply("killCounts"));
			}
			log.info("Codex: recovered bank/shared bank/kill counts from the previous session");
		}
		catch (Exception ex)
		{
			log.debug("Codex: could not read back {}", OUT, ex);
		}
	}

	private void loadNames()
	{
		named.clear();
		try (InputStream in = CodexPlugin.class.getResourceAsStream(VARBIT_RESOURCE))
		{
			if (in == null)
			{
				log.warn("Codex: {} missing from the jar, named state will be empty", VARBIT_RESOURCE);
				return;
			}
			try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)))
			{
				String line;
				while ((line = r.readLine()) != null)
				{
					int bar = line.indexOf('|');
					if (bar <= 0)
					{
						continue;
					}
					try
					{
						named.add(new Named(line.substring(0, bar),
							Integer.parseInt(line.substring(bar + 1).trim())));
					}
					catch (NumberFormatException ignored)
					{
						// a malformed line costs us one varbit, not the whole file
					}
				}
			}
		}
		catch (IOException ex)
		{
			log.warn("Codex: could not read {}", VARBIT_RESOURCE, ex);
		}
	}

	@Subscribe
	public void onGameStateChanged(GameStateChanged e)
	{
		if (e.getGameState() == GameState.LOGGED_IN)
		{
			clientThread.invokeLater(this::collect);
			}
	}

	@Subscribe
	public void onWidgetLoaded(WidgetLoaded e)
	{
		if (config.readContainers() && e.getGroupId() == InterfaceID.SHARED_BANK)
		{
			// give the interface a tick to populate before reading it
			clientThread.invokeLater(sharedBank::ler);
		}
	}

	@Subscribe
	public void onChatMessage(ChatMessage e)
	{
		if (!config.readKillCounts())
		{
			return;
		}
		ChatMessageType t = e.getType();
		if (t == ChatMessageType.GAMEMESSAGE || t == ChatMessageType.SPAM
			|| t == ChatMessageType.FRIENDSCHATNOTIFICATION)
		{
			if (killCounts.onMessage(e.getMessage()))
			{
				visto.put("killCounts", System.currentTimeMillis());
			}
		}
	}

	@Subscribe
	public void onVarbitChanged(VarbitChanged e)
	{
		JsonObject o = new JsonObject();
		o.addProperty("t", System.currentTimeMillis());
		o.addProperty("varp", e.getVarpId());
		o.addProperty("index", e.getIndex());
		if (e.getVarbitId() != -1)
		{
			o.addProperty("varbit", e.getVarbitId());
		}
		o.addProperty("value", e.getValue());

		synchronized (pending)
		{
			if (pending.size() < MAX_PENDING)
			{
				pending.add(gson.toJson(o));
			}
		}
	}

	/** Runs on the executor: flush the change log, then ask the client thread for a fresh read. */
	private void tick()
	{
		try
		{
			flushChanges();
			clientThread.invoke(this::collect);
		}
		catch (Exception ex)
		{
			log.debug("Codex tick failed", ex);
		}
	}

	/**
	 * Must run on the client thread. Gathers everything into a detached JsonObject,
	 * then hands it to the executor so no disk IO happens here.
	 */
	private void collect()
	{
		if (client.getGameState() != GameState.LOGGED_IN)
		{
			return;
		}

		final long agora = System.currentTimeMillis();
		JsonObject root = new JsonObject();
		root.addProperty("timestamp", agora);
		root.addProperty("rsn", client.getLocalPlayer() != null
			? client.getLocalPlayer().getName() : null);
		root.addProperty("world", client.getWorld());

		if (config.readSkills())
		{
			JsonObject skills = new JsonObject();
			for (Skill s : Skill.values())
			{
				JsonObject o = new JsonObject();
				o.addProperty("real", client.getRealSkillLevel(s));
				o.addProperty("boosted", client.getBoostedSkillLevel(s));
				o.addProperty("xp", client.getSkillExperience(s));
				skills.add(s.getName(), o);
			}
			root.add("skills", skills);
			visto.put("skills", agora);
		}

		if (config.readQuests())
		{
			JsonObject quests = new JsonObject();
			for (Quest q : Quest.values())
			{
				try
				{
					quests.addProperty(q.getName(), q.getState(client).name());
				}
				catch (Exception ignored)
				{
					// a quest the client can't resolve shouldn't cost us the rest
				}
			}
			root.add("quests", quests);
			visto.put("quests", agora);
		}

		if (config.readKillCounts())
		{
			JsonObject kc = new JsonObject();
			killCounts.snapshot().forEach(kc::addProperty);
			root.add("killCounts", kc);
		}

		if (config.readContainers())
		{
			containers.collect(root);
			sharedBank.collect(root);
			if (sharedBank.vistoEm() > 0)
			{
				visto.put("sharedBank", sharedBank.vistoEm());
			}
			visto.put("inventory", agora);
			visto.put("equipment", agora);
			if (containers.bancoVistoEm() > 0)
			{
				visto.put("bank", containers.bancoVistoEm());
			}
		}

		int[] varps = client.getVarps();

		if (config.readVarps() && varps != null)
		{
			JsonArray arr = new JsonArray();
			for (int v : varps)
			{
				arr.add(v);
			}
			root.add("varps", arr);
		}

		if (config.readVarbits() && varps != null)
		{
			// Only non-zero values are written: almost all 13k varbits are 0, and the
			// consumer knows any absent name is 0.
			JsonObject set = new JsonObject();
			int nonZero = 0;
			for (Named n : named)
			{
				int v;
				try
				{
					v = client.getVarbitValue(varps, n.id);
				}
				catch (Exception ex)
				{
					continue;
				}
				if (v != 0)
				{
					set.addProperty(n.name, v);
					nonZero++;
				}
			}
			root.add("varbits", set);
			root.addProperty("varbitsNamed", named.size());
			root.addProperty("varbitsNonZero", nonZero);
			visto.put("varbits", agora);
		}

		root.add("freshness", frescura(agora));

		final String json = gson.toJson(root);
		executor.execute(() -> write(json));
	}

	/**
	 * Diz, por secção, quando foi vista pela última vez e como se actualiza. Sem isto
	 * um collection log de há três semanas parece tão fresco como o nível de Sailing.
	 */
	private JsonObject frescura(long agora)
	{
		JsonObject f = new JsonObject();
		for (String secao : new String[]{"skills", "quests", "varbits", "inventory",
			"equipment", "bank", "sharedBank", "killCounts"})
		{
			JsonObject o = new JsonObject();
			Long v = visto.get(secao);
			boolean live = !"killCounts".equals(secao) && !secao.toLowerCase().contains("bank");
			o.addProperty("live", live);
			if (v != null)
			{
				o.addProperty("lastSeen", v);
				o.addProperty("ageSeconds", (agora - v) / 1000);
			}
			else
			{
				o.add("lastSeen", null);
			}
			if (!live)
			{
				o.addProperty("refresh", secao.toLowerCase().contains("bank")
					? ("sharedBank".equals(secao)
						? "Open the group shared bank — its contents only exist while the interface is open"
						: "Open your bank — the game only sends its contents while it is open")
					: "Kill the boss, or check its count in game — these only arrive as chat messages");
			}
			f.add(secao, o);
		}
		return f;
	}

	private void write(String json)
	{
		try
		{
			Files.write(TMP.toPath(), json.getBytes(StandardCharsets.UTF_8));
			Files.move(TMP.toPath(), OUT.toPath(), StandardCopyOption.REPLACE_EXISTING);
		}
		catch (IOException ex)
		{
			log.debug("Codex: could not write {}", OUT, ex);
		}
	}

	private void flushChanges()
	{
		final StringBuilder sb = new StringBuilder();
		synchronized (pending)
		{
			if (pending.isEmpty())
			{
				return;
			}
			String line;
			while ((line = pending.poll()) != null)
			{
				sb.append(line).append('\n');
			}
		}

		try (Writer w = Files.newBufferedWriter(CHANGES.toPath(), StandardCharsets.UTF_8,
			StandardOpenOption.CREATE, StandardOpenOption.APPEND))
		{
			w.write(sb.toString());
		}
		catch (IOException ex)
		{
			log.debug("Codex: could not append changes", ex);
		}
	}
}
