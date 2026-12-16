package com.tom.createelevatorcc;

import com.simibubi.create.AllBlockEntityTypes;
import dan200.computercraft.api.ComputerCraftAPI;
import dan200.computercraft.api.peripheral.PeripheralCapability;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod(CreateElevatorCCMod.MOD_ID)
public class CreateElevatorCCMod {
    public static final String MOD_ID = "createelevatorcc";

    public CreateElevatorCCMod(IEventBus modBus) {
        modBus.addListener(this::setup);
        modBus.addListener(EventPriority.HIGHEST, this::registerCapabilities);
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post event) -> ElevatorCache.tick());
    }

    private void setup(final FMLCommonSetupEvent event) {
        event.enqueueWork(() -> ComputerCraftAPI.registerGenericSource(new ElevatorMethods()));
    }

    private void registerCapabilities(final RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(
                PeripheralCapability.get(),
                AllBlockEntityTypes.ELEVATOR_CONTACT.get(),
                (be, context) -> new ElevatorContactPeripheral(be)
        );
    }
}
