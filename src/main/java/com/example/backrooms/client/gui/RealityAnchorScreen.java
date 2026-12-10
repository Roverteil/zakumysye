package com.example.backrooms.client.gui;

import com.example.backrooms.Backrooms;
import com.example.backrooms.block.entity.RealityAnchorBlockEntity;
import com.example.backrooms.client.bbmodel.RealityAnchorVisuals;
import com.example.backrooms.menu.ModMenus;
import com.example.backrooms.menu.RealityAnchorMenu;
import com.mojang.math.Axis;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = Backrooms.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class RealityAnchorScreen extends AbstractContainerScreen<RealityAnchorMenu> {
    private static final ResourceLocation TEXTURE = new ResourceLocation(Backrooms.MOD_ID, "textures/gui/reality_anchor_ra1.png");
    private static final int SWITCH_X = 128;
    private static final int SWITCH_Y = 76;
    private static final int SWITCH_GAP = 32;
    private static final int SWITCH_COUNT = 3;

    public RealityAnchorScreen(RealityAnchorMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 230;
        imageHeight = 219;
    }

    @SubscribeEvent
    public static void register(FMLClientSetupEvent event) {
        event.enqueueWork(() -> MenuScreens.register(ModMenus.REALITY_ANCHOR.get(), RealityAnchorScreen::new));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderTooltip(graphics, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {}

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.blit(TEXTURE, leftPos, topPos, 0, 0, imageWidth, imageHeight);
        var blockEntity = minecraft.level.getBlockEntity(menu.anchorPos());
        var controls = RealityAnchorVisuals.controls(blockEntity instanceof RealityAnchorBlockEntity anchor ? anchor : null);
        drawNeedle(graphics, controls.needleDegrees());
        int hovered = switchAt(mouseX, mouseY);
        for (int i = 0; i < SWITCH_COUNT; i++) {
            drawSwitch(graphics, leftPos + SWITCH_X + i * SWITCH_GAP, topPos + SWITCH_Y, controls.lever(i), i == hovered);
        }
    }

    private void drawNeedle(GuiGraphics graphics, float angle) {
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(leftPos + 62.5F, topPos + 81F, 1);
        pose.mulPose(Axis.ZP.rotationDegrees(angle - RealityAnchorVisuals.NEEDLE_REST_ANGLE));
        pose.scale(1.12F, 1.12F, 1);
        graphics.blit(TEXTURE, -3, -23, 5, 224, 19, 27);
        pose.popPose();
    }

    private static void drawSwitch(GuiGraphics graphics, int x, int y, float amount, boolean hover) {
        boolean up = amount >= 0.5F;
        int leverY = y + 7 - Math.round(3 * amount);
        if (hover) {
            graphics.blit(TEXTURE, x - 1, y - 1, 96, 228, 18, 18);
            graphics.blit(TEXTURE, x + 4, leverY - 1, up ? 121 : 141, up ? 231 : 233, 8, up ? 9 : 10);
        } else {
            graphics.blit(TEXTURE, x, y, 37, 229, 16, 16);
            graphics.blit(TEXTURE, x + 5, leverY, up ? 62 : 82, up ? 232 : 234, 6, up ? 7 : 8);
        }
    }

    private int switchAt(double mouseX, double mouseY) {
        double x = mouseX - leftPos, y = mouseY - topPos;
        if (y < SWITCH_Y - 1 || y >= SWITCH_Y + 17) return -1;
        for (int i = 0; i < SWITCH_COUNT; i++) {
            int left = SWITCH_X + i * SWITCH_GAP;
            if (x >= left - 1 && x < left + 17) return i;
        }
        return -1;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        int control = switchAt(mouseX, mouseY);
        if (button == 0 && control >= 0 && minecraft.gameMode != null) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, control);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
