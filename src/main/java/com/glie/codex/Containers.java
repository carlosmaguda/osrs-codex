package com.glie.codex;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import javax.inject.Inject;
import javax.inject.Singleton;
import net.runelite.api.Client;
import net.runelite.api.Item;
import net.runelite.api.ItemComposition;
import net.runelite.api.ItemContainer;
import net.runelite.api.gameval.InventoryID;

/**
 * Inventory, worn equipment and bank.
 *
 * The bank is only sent to the client while the bank interface is open, so its contents
 * are remembered from the last time it was seen rather than dropped when it closes —
 * with the timestamp reported alongside, so nobody mistakes an old bank for a current one.
 */
@Singleton
class Containers
{
	@Inject
	private Client client;

	private JsonObject bancoEmCache = null;
	private long bancoVistoEm = 0;

	long bancoVistoEm()
	{
		return bancoVistoEm;
	}

	/** Restores a bank remembered from a previous session, with the time it was seen. */
	void restaurar(JsonObject banco, long vistoEm)
	{
		if (banco != null && banco.has("items"))
		{
			bancoEmCache = banco;
			bancoVistoEm = vistoEm;
		}
	}

	/** Must run on the client thread. */
	void collect(JsonObject root)
	{
		JsonObject inv = ler(InventoryID.INV);
		if (inv != null)
		{
			root.add("inventory", inv);
		}

		JsonObject worn = ler(InventoryID.WORN);
		if (worn != null)
		{
			root.add("equipment", worn);
		}

		JsonObject bank = ler(InventoryID.BANK);
		if (bank != null && bank.getAsJsonArray("items").size() > 0)
		{
			bancoEmCache = bank;
			bancoVistoEm = System.currentTimeMillis();
		}
		if (bancoEmCache != null)
		{
			root.add("bank", bancoEmCache);
		}
	}

	private JsonObject ler(int id)
	{
		ItemContainer c = client.getItemContainer(id);
		if (c == null)
		{
			return null;
		}

		JsonArray arr = new JsonArray();
		long valor = 0;
		int contagem = 0;

		for (Item item : c.getItems())
		{
			int itemId = item.getId();
			if (itemId <= 0 || item.getQuantity() <= 0)
			{
				continue;
			}

			JsonObject o = new JsonObject();
			o.addProperty("id", itemId);
			o.addProperty("quantity", item.getQuantity());

			try
			{
				ItemComposition def = client.getItemDefinition(itemId);
				o.addProperty("name", def.getName());
				o.addProperty("price", def.getPrice());
				o.addProperty("haPrice", def.getHaPrice());
				// the reliable placeholder test: a real item has no placeholder template
				boolean placeholder = def.getPlaceholderTemplateId() != -1;
				if (placeholder)
				{
					o.addProperty("placeholder", true);
				}
				else
				{
					valor += (long) def.getPrice() * item.getQuantity();
					contagem += item.getQuantity();
				}
				if (def.getNote() != -1)
				{
					o.addProperty("noted", true);
				}
			}
			catch (Exception ignored)
			{
				// an unresolvable id costs us its name, not the whole container
			}

			arr.add(o);
		}

		JsonObject out = new JsonObject();
		out.addProperty("itemCount", contagem);
		out.addProperty("value", valor);
		out.add("items", arr);
		return out;
	}
}
