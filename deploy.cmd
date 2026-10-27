@echo off
cd /d "%~dp0"
tar -C web -cf - . | ssh dopita.app ^
 "set -e; d=/srv/web/reedux.app; rm -rf $d.new $d.old; mkdir $d.new; tar --no-same-owner -xf - -C $d.new; sed -i 's/^const BUILT = ./&'$(date +%%F)'/' $d.new/js/dialogs.js; chmod -R u=rwX,go=rX $d.new; mv $d $d.old; mv $d.new $d; rm -rf $d.old" ^
 && echo Deployed https://reedux.app
pause
