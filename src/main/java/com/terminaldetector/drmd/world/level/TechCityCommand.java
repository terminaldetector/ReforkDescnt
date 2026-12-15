package com.terminaldetector.drmd.world.level;

import com.terminaldetector.drmd.forge.command.v2.CommandRegistrationCallback;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.text.ClickEvent;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import static net.minecraft.server.command.CommandManager.literal;
import static com.terminaldetector.drmd.world.level.TechCity.*;

/** Read-only survey. The links only prefill the vanilla command line. */
final class TechCityCommand {
    private TechCityCommand() {}
    static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) ->
                dispatcher.register(literal("drmdcity").executes(c -> survey(c.getSource()))));
    }

    private static int survey(ServerCommandSource source) {
        if (PlanetScale.of(source.getWorld())==null) {
            source.sendError(Text.translatable("message.drmd.city.world"));
            return 0;
        }
        source.sendFeedback(()->Text.translatable("message.drmd.city.survey", CENTER_X, DECK_Y, CENTER_Z),false);
        point(source,"view",65,107,110,150,29);
        point(source,"entrance",0,1,60,180,0);
        point(source,"drain",2,SEWER+1,72,180,0);
        point(source,"rotary",16,49,80,-90,13);
        point(source,"linear",-16,49,80,-90,13);
        return 1;
    }

    private static void point(ServerCommandSource source,String key,int dx,int h,int dz,int yaw,int pitch) {
        var at=new BlockPos(CENTER_X+dx,DECK_Y+h,CENTER_Z+dz);
        if (!source.getWorld().getWorldBorder().contains(at) || source.getWorld().isOutOfHeightLimit(at)) return;
        String destination=(at.getX()+.5)+" "+at.getY()+" "+(at.getZ()+.5);
        String command="/tp @s "+destination+" "+yaw+" "+pitch;
        var line=Text.translatable("message.drmd.city."+key).append("   ");
        line.append(Text.literal(destination).styled(style->source.hasPermissionLevel(2)
                ? style.withUnderline(true).withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND,command))
                : style));
        source.sendFeedback(()->line,false);
    }
}
