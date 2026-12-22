param([string]$Sdk='D:\agent\bin\localzh\android-sdk')
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
Push-Location $PSScriptRoot
try {
    $bt="$Sdk\build-tools\36.0.0"
    $platform="$Sdk\platforms\android-37.0\android.jar"
    $hashes=@{
        aidl='33FE7191CDD69FCB66D649264F3B0C47ACB2F3D6343AFC05B98DBBFF6F221963'
        api='4DEF9BDE498EF8626614C2FC5DB9AF4749C86F16F6C33E3F5658D35E70BAB59B'
        provider='B0F18CD9812464EC171C53CAC93A819FE411718A3965C311F01EB4DE265381B3'
        shared='4659642C9339BE0A26E9C65BB8648F7AD6D8F4A465F557993CCBC78802381635'
    }
    New-Item -Force -ItemType Directory out/deps,out/tmp | Out-Null
    $libs=foreach($part in $hashes.Keys){
        $aar="out/deps/$part.aar"
        if(!(Test-Path $aar)){curl.exe -fsSL "https://repo.maven.apache.org/maven2/dev/rikka/shizuku/$part/13.1.5/$part-13.1.5.aar" -o $aar}
        if((Get-FileHash $aar).Hash -ne $hashes[$part]){throw "Bad dependency $part"}
        tar -xf $aar -C out/deps classes.jar
        Move-Item out/deps/classes.jar "out/deps/$part.jar" -Force
        "out/deps/$part.jar"
    }
    $src=(Get-ChildItem src/*.java).FullName
    javac -encoding UTF-8 --release 11 -classpath "$platform;$($libs -join ';')" -d out/tmp $src
    jar cf out/tmp/app.jar -C out/tmp org
    & "$bt\d8.bat" --lib $platform --min-api 29 --output out/tmp out/tmp/app.jar @libs
    & "$bt\aapt2.exe" link -I $platform --manifest AndroidManifest.xml -o out/tmp/base.apk
    jar uf out/tmp/base.apk -C out/tmp classes.dex
    & "$bt\zipalign.exe" -f 4 out/tmp/base.apk out/tmp/aligned.apk
    $key='out/local-test.jks'
    if(!(Test-Path $key)){
        keytool -genkeypair -keystore $key -alias local -storepass android -keypass android -dname 'CN=DotAbyss Local Test' -keyalg RSA -keysize 3072 -validity 10000
    }
    & "$bt\apksigner.bat" sign --ks $key --ks-pass pass:android --out out/tmp/test.apk out/tmp/aligned.apk
    & "$bt\apksigner.bat" verify out/tmp/test.apk
    if(Test-Path out/DotAbyss.apk){Copy-Item out/DotAbyss.apk out/previous.apk -Force}
    Move-Item out/tmp/test.apk out/DotAbyss.apk -Force
    (Get-FileHash out/DotAbyss.apk).Hash
}finally{
    $tempPath=Join-Path $PSScriptRoot 'out\tmp'
    if((Test-Path $tempPath) -and ((Resolve-Path $tempPath).Path -eq $tempPath)){Remove-Item -LiteralPath $tempPath -Recurse -Force}
    Pop-Location
}
