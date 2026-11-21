using Epidemic.ScriptApi;
[ScriptComponent("arena.ManagedTurret")]
public sealed class ArenaManagedTurret {
    [ScriptField] public long Damage {get;set;} = 7;
    [ScriptField] public double Range {get;set;} = 6;
    [ScriptField] public double FireRate {get;set;} = 4;
    [GraphOperation("arena.ManagedTurret.DamageSelf.v1")]
    public long DamageSelf(long ignored) {
        if(!double.IsFinite(Range)||!double.IsFinite(FireRate)||Range<0||FireRate<=0)throw new System.ArgumentOutOfRangeException();
        Gameplay.Call("gameplay.turret.range.v1",checked((long)(Range*100)));
        Gameplay.Call("gameplay.turret.cooldown.v1",System.Math.Max(1,checked((long)(60/FireRate))));
        Gameplay.Call("gameplay.turret.damage.v1",Damage);
        Gameplay.ApplyDamage(Damage);
        Gameplay.Award(1);
        return Gameplay.Health;
    }
}
