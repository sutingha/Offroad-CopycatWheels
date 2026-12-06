package com.suting.copycatwheels.content.block.copycat_wheel_mount_ii_engine;

import com.jesz.createdieselgenerators.CDGRegistries;
import com.jesz.createdieselgenerators.CDGSoundEvents;
import com.jesz.createdieselgenerators.fuel_type.FuelType;
import com.suting.copycatwheels.content.block.copycat_wheel_mount_ii.CopycatWheelMountIIBlock;
import com.suting.copycatwheels.content.block.copycat_wheel_mount_ii.CopycatWheelMountIIBlockEntity;
import com.suting.copycatwheels.registry.CopycatWheelsBlockEntityTypes;
import net.createmod.catnip.platform.CatnipServices;
import net.minecraft.ChatFormatting; 
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;

import java.util.List;

public class CopycatWheelMountIIEngineBlockEntity extends CopycatWheelMountIIBlockEntity {
    public final FluidTank tank = new FluidTank(1000);
    private float fuelDebt = 0f;

    private FuelType cachedFuelType = FuelType.EMPTY;
    private FluidStack lastCachedFluid = FluidStack.EMPTY;
    private float cachedSpeed = 0f;
    private float cachedCapacity = 0f;
    private float cachedBurn = 0f;

    private float lastGeneratedSpeed = 0f;

    private boolean silencerInstalled = false;

    private static final float FUEL_CONSUMPTION_MULTIPLIER = 5.0f;

    @OnlyIn(Dist.CLIENT)
    private EngineSoundInstance soundInstance;

    public CopycatWheelMountIIEngineBlockEntity(BlockPos pos, BlockState state) {
        super(CopycatWheelsBlockEntityTypes.COPYCAT_WHEEL_MOUNT_II_ENGINE.get(), pos, state);
    }

    public boolean hasSilencer() { 
        return silencerInstalled; 
    }

    public void setSilencer(boolean value) {
        if (this.silencerInstalled == value) return;
        this.silencerInstalled = value;
        this.setChanged();
        this.sendData();
    }
    @Override
    public void tick() {
        super.tick();

        if (level == null) return;

        updateFuelCache();

        if (!level.isClientSide) {
            float currentSpeed = getGeneratedSpeed();

            if (Math.abs(lastGeneratedSpeed - currentSpeed) > 0.1f) {
                lastGeneratedSpeed = currentSpeed;
                this.reActivateSource = true; 
            }

            float brakeSignal = level.getSignal(worldPosition.below(), Direction.DOWN);
            float throttle = Math.max(0.0f, 1.0f - (brakeSignal / 15.0f));
            
            float fuelThrottle = throttle == 0 ? 0 : 0.25f + throttle * 0.75f;

            if (fuelThrottle > 0 && cachedBurn > 0 && tank.getFluidAmount() > 0) {
                fuelDebt += (cachedBurn * fuelThrottle * FUEL_CONSUMPTION_MULTIPLIER) / 20.0f;
                
                boolean fluidChanged = false;
                while (fuelDebt >= 1.0f) {
                    int drained = tank.drain(1, IFluidHandler.FluidAction.EXECUTE).getAmount();
                    if (drained > 0) {
                        fluidChanged = true;
                        fuelDebt -= 1.0f;
                    } else {
                        break;
                    }
                }

                if (fluidChanged) {
                    this.setChanged();
                    this.sendData();
                }
            } else {
                fuelDebt = 0;
            }
        } else {
            CatnipServices.PLATFORM.executeOnClientOnly(() -> this::tickClient);
        }
    }

    private void updateFuelCache() {
        FluidStack currentFluid = tank.getFluid();
        if (!FluidStack.isSameFluid(currentFluid, lastCachedFluid)) {
            lastCachedFluid = currentFluid.copy();
            var reg = level.registryAccess().lookupOrThrow(CDGRegistries.FUEL_TYPE);
            cachedFuelType = FuelType.getTypeFor(reg, currentFluid.getFluid());
            
            if (cachedFuelType != FuelType.EMPTY) {
                float speed = cachedFuelType.getGenerated(this).speed();
                float strength = cachedFuelType.getGenerated(this).strength();
                cachedSpeed = speed;
                cachedCapacity = speed == 0 ? 0 : strength / speed;
                cachedBurn = cachedFuelType.getGenerated(this).burn();
            } else {
                cachedSpeed = 0;
                cachedCapacity = 0;
                cachedBurn = 0;
            }
        }
    }

    @Override
    public float getGeneratedSpeed() {
        if (level == null || cachedFuelType == FuelType.EMPTY || tank.getFluidAmount() <= 0) {
            return 0;
        }

        int brakeSignal = level.getSignal(worldPosition.below(), Direction.DOWN);
        float throttle = Math.max(0.0f, 1.0f - (brakeSignal / 15.0f)); 

        Direction facing = getBlockState().getValue(CopycatWheelMountIIBlock.HORIZONTAL_FACING);
        return convertToDirection(cachedSpeed * throttle, facing);
    }

    @Override
    public float calculateAddedStressCapacity() {
        if (getGeneratedSpeed() == 0) return 0;
        lastCapacityProvided = cachedCapacity;
        return lastCapacityProvided;
    }

    @OnlyIn(Dist.CLIENT)
    protected void tickClient() {
        if (level == null) return;

        boolean shouldPlay = getGeneratedSpeed() != 0 && !silencerInstalled;

        if (shouldPlay) {
            if (soundInstance == null || soundInstance.isStopped()) {
                soundInstance = new EngineSoundInstance(CDGSoundEvents.ENGINE_NORMAL.get(), SoundSource.NEUTRAL, Vec3.atCenterOf(getBlockPos()), 0.2f);
                Minecraft.getInstance().getSoundManager().play(soundInstance);
            } else if (soundInstance.active()) {
                soundInstance.keepAlive();
                soundInstance.setPitch(1.0f); 
                soundInstance.setVolume(0.5f);
            }
        } else {
            if (soundInstance != null) {
                soundInstance.fadeOut();
                soundInstance = null;
            }
        }
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        if (getGeneratedSpeed() != 0) {
            super.addToGoggleTooltip(tooltip, isPlayerSneaking);
        }

        if (tank != null) {
            containedFluidTooltip(tooltip, isPlayerSneaking, tank);
        }
        
        if (silencerInstalled) {
            tooltip.add(Component.translatable("copycatwheels.goggles.silenced").withStyle(ChatFormatting.GRAY));
        }
        
        return true;
    }

    @Override
    public void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.put("Tank", tank.writeToNBT(registries, new CompoundTag()));
        tag.putFloat("FuelDebt", fuelDebt);
        tag.putBoolean("Silencer", silencerInstalled); 
    }

    @Override
    public void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (tag.contains("Tank")) {
            tank.readFromNBT(registries, tag.getCompound("Tank"));
        }
        fuelDebt = tag.getFloat("FuelDebt");
        silencerInstalled = tag.getBoolean("Silencer"); 
        lastCachedFluid = FluidStack.EMPTY; 
    }
}