package cn.local.scrollguard;
import android.service.quicksettings.*;
public final class StopTileService extends TileService {
    @Override public void onClick(){super.onClick();new Store(this).prefs.edit().putBoolean("autoRunConfigured",true).putBoolean("running",false).apply();if(GuardService.instance!=null)GuardService.instance.stopAll();onStartListening();}
    @Override public void onStartListening(){Tile t=getQsTile();if(t!=null){t.setLabel("停止止滑");t.setState(Tile.STATE_ACTIVE);t.updateTile();}}
}
