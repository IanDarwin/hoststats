jar:
	javac -d classes HostStats.java
	cd classes; jar -c -f ../hoststats.jar --main-class=com.darwinsys.hoststats.HostStats com
run_from_jar:	jar
	java -jar hoststats.jar 
install:	jar
	cp hoststats.jar ~/lib/
	cp hoststats.sh ~/scripts/hoststats
