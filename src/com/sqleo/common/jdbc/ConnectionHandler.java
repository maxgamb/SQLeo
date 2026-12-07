/*
 *
 * Modified by SQLeo Visual Query Builder :: java database frontend with join definitions
 * Copyright (C) 2012 anudeepgade@users.sourceforge.net
 * 
 * SQLeonardo :: java database frontend
 * Copyright (C) 2004 nickyb@users.sourceforge.net
 * 
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License
 * as published by the Free Software Foundation; either version 2
 * of the License, or (at your option) any later version.
 * 
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * 
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA  02111-1307, USA.
 *
 */

package com.sqleo.common.jdbc;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Hashtable;

import com.sqleo.common.jdbc.interceptor.ReadonlySqlCommandInterceptor;
import com.sqleo.common.jdbc.wrapper.ConnectionWrapper;

public class ConnectionHandler
{
	// Ticket #336 - read only connection
    private ConnectionWrapper connection;
    private Hashtable metacache;
    
    public ConnectionHandler(Connection connection, boolean readonly)
    {
    	try {
    		if(connection!=null){
    			connection.setAutoCommit(ConnectionAssistant.getAutoCommitPrefered());
    		}
		} catch (SQLException e1) {
			e1.printStackTrace();
		}
    	// Ticket #336 - read only connection
        this.connection = new ConnectionWrapper(connection);
        connection = this.connection;
        if (readonly){
        	this.connection.addStatementInterceptor(new ReadonlySqlCommandInterceptor());
        }
		
		metacache = new Hashtable();
		try
		{
			metacache.put("$maxColumnNameLength",new Integer(connection.getMetaData().getMaxColumnNameLength()));
			metacache.put("$identifierQuoteString",connection.getMetaData().getIdentifierQuoteString());
			
			metacache.put("$supportsSchema", Boolean.valueOf(connection.getMetaData().supportsSchemasInTableDefinitions()));
		}
		catch(Exception e)
		{ /* do_nothing	*/ }
		
		loadSchemas();
		loadTableTypes();
		loadConnectionInfos();
    }
    
	private boolean supportsSchema()
	{
		return Boolean.TRUE.equals(metacache.get("$supportsSchema"));
	}
    
	private void loadSchemas()
	{
		ArrayList schemas = new ArrayList();
		metacache.put("$schema_names",schemas);
		
		try
		{
            if (this.supportsSchema()) {
                try (ResultSet rs = connection.getMetaData().getSchemas()) {
                    while (rs.next()) {
                        String value = rs.getString(1);
                        if (value != null && !value.trim().isEmpty() && !schemas.contains(value.trim())) {
                            schemas.add(value.trim());
                        }
                    }
                }
            }
		}
		catch(Exception e)
		{ /* do_nothing	*/ }
	}
    
	private void loadTableTypes()
	{
		ArrayList tableTypes = new ArrayList();
		metacache.put("$table_types",tableTypes);
		
		try
		{
			ResultSet rs = connection.getMetaData().getTableTypes();
			while(rs.next())
			{
				String type = rs.getString(1).trim();
				if(!tableTypes.contains(type)) tableTypes.add(type);
			}
			rs.close();
		}
		catch(Exception e)
		{ /* do_nothing	*/ }
	}
	
	private void loadConnectionInfos()
	{
		ArrayList infos = new ArrayList();
		metacache.put("$connection_infos",infos);
		
		try
		{
			String[] info = new String[2];
			info[0] = "Database product name";
			info[1] = connection.getMetaData().getDatabaseProductName();
			infos.add(info);
			
			info = new String[2];
			info[0] = "Database product version";
			info[1] = connection.getMetaData().getDatabaseProductVersion();
			infos.add(info);
			
			info = new String[2];
			info[0] = "Driver name";
			info[1] = connection.getMetaData().getDriverName();
			infos.add(info);
			
			info = new String[2];
			info[0] = "Driver version";
			info[1] = connection.getMetaData().getDriverVersion();
			infos.add(info);
		}
		catch(Exception e)
		{ /* do_nothing	*/ }
	}
    
    /* bad */
    public Connection get()
    {
    	return connection;
    }
    
	public void close() throws SQLException
	{
		connection.close();
	}
	
	public ArrayList getArrayList(String key)
	{
		return (ArrayList)metacache.get(key);
	}
	
	public Object getObject(String key)
	{
		return metacache.get(key);
	}

	public String getDatabaseProductName() throws SQLException
	{
		return connection.getMetaData().getDatabaseProductName();
	}

}