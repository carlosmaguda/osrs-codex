package com.glie.codex;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.api.Client;
import net.runelite.api.ItemComposition;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.widgets.Widget;

/**
 * The group ironman shared bank.
 *
 * It has no item container of its own — the contents only exist as widget children while
 * the interface is open. So we read it when it opens and remember it, alongside the time
 * it was seen, exactly like the personal bank.
 */
@Singleton
class SharedBank
{
	@Inject
	private Client client;

	private JsonObject cache = null;
	private long vistoEm = 0;

	long vistoEm()
	{
		return vistoEm;
	}

	/** Restores a shared bank remembered from a previous session. */
	void restaurar(JsonObject b, long em)
	{
		if (b != null && b.has("items"))
		{
			cache = b;
			vistoEm = em;
		}
	}

	/** Must run on the client thread. Called when the shared bank interface loads. */
	void ler()
	{
		Widget raiz = client.getWidget(InterfaceID.SHARED_BANK, 0);
		if (raiz == null)
		{
			return;
		}

		JsonArray arr = new JsonArray();
		long valor = 0;
		int contagem = 0;

		// the item slots sit among the dynamic children of one of the root's descendants,
		// so walk the whole subtree rather than guessing a child index
		for (Widget w : descendentes(raiz))
		{
			int id = w.getItemId();
			int qty = w.getItemQuantity();
			if (id <= 0 || qty <= 0)
			{
				continue;
			}

			JsonObject o = new JsonObject();
			o.addProperty("id", id);
			o.addProperty("quantity", qty);
			try
			{
				ItemComposition def = client.getItemDefinition(id);
				o.addProperty("name", def.getName());
				o.addProperty("price", def.getPrice());
				if (def.getPlaceholderTemplateId() != -1)
				{
					o.addProperty("placeholder", true);
				}
				else
				{
					valor += (long) def.getPrice() * qty;
					contagem += qty;
				}
			}
			catch (Exception ignored)
			{
				// an unresolvable id costs us its name, not the container
			}
			arr.add(o);
		}

		if (arr.size() == 0)
		{
			return;
		}

		JsonObject out = new JsonObject();
		out.addProperty("itemCount", contagem);
		out.addProperty("value", valor);
		out.add("items", arr);
		cache = out;
		vistoEm = System.currentTimeMillis();
	}

	void collect(JsonObject root)
	{
		if (cache != null)
		{
			root.add("sharedBank", cache);
		}
	}

	private java.util.List<Widget> descendentes(Widget w)
	{
		java.util.List<Widget> out = new java.util.ArrayList<>();
		// getChildren() overlaps getDynamicChildren()/getStaticChildren(), so the same
		// widget is reachable by more than one path — track identity or items double up
		java.util.Set<Widget> vistos = java.util.Collections.newSetFromMap(
			new java.util.IdentityHashMap<>());
		java.util.Deque<Widget> pilha = new java.util.ArrayDeque<>();
		pilha.push(w);
		while (!pilha.isEmpty() && out.size() < 20000)
		{
			Widget cur = pilha.pop();
			if (cur == null || !vistos.add(cur))
			{
				continue;
			}
			out.add(cur);
			for (Widget[] grupo : new Widget[][]{
				cur.getDynamicChildren(), cur.getStaticChildren(), cur.getChildren()})
			{
				if (grupo == null)
				{
					continue;
				}
				for (Widget c : grupo)
				{
					if (c != null && c != cur)
					{
						pilha.push(c);
					}
				}
			}
		}
		return out;
	}
}
